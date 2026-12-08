package com.passforge.core

import com.passforge.core.crypto.AesGcmCipher
import com.passforge.core.crypto.BadAuthTagException
import com.passforge.core.crypto.Base64Codec
import com.passforge.core.crypto.EncryptionTag
import com.passforge.core.crypto.KdfParams
import com.passforge.core.crypto.PassForgeJson
import com.passforge.core.crypto.VaultCrypto
import com.passforge.core.domain.CustomField
import com.passforge.core.domain.CustomFieldType
import com.passforge.core.domain.Folder
import com.passforge.core.domain.ItemContent
import com.passforge.core.domain.SecurityCheckExclusion
import com.passforge.core.domain.SshKeyType
import com.passforge.core.domain.Vault
import com.passforge.core.domain.VaultItem
import com.passforge.core.generators.PassphraseOptions
import com.passforge.core.generators.PasswordGenerator
import com.passforge.core.generators.RandomPasswordOptions
import com.passforge.core.generators.SshKeyGenerator
import com.passforge.core.generators.UsernameGenerator
import com.passforge.core.security.PasswordScore
import com.passforge.core.security.PasswordStrengthAnalyzer
import com.passforge.core.security.SecurityAnalyzer
import com.passforge.core.sync.EncryptedSyncSnapshot
import com.passforge.core.sync.GitSyncConfig
import com.passforge.core.sync.GitSyncEngine
import com.passforge.core.totp.TotpAlgorithm
import com.passforge.core.totp.TotpEngine
import com.passforge.core.totp.TotpSpec
import com.passforge.core.transfer.ImportExportEngine
import com.passforge.core.transfer.PlainBackupBundle
import org.eclipse.jgit.api.Git
import org.junit.Assert.assertArrayEquals
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class PassForgeCoreTest {

    private fun fastTestKdf() = KdfParams.createDefault(iterations = 1, memoryKb = 1024, parallelism = 1)

    @Test
    fun `full key hierarchy encrypts and decrypts vault folder item and rejects wrong password`() {
        val password = "correct-horse-battery-staple".toCharArray()
        val (manifest, rootKey) = VaultCrypto.initializeVaultSystem(password, fastTestKdf())

        val vault = Vault(id = "v1", name = "Personal", isPrimary = true, createdAt = 100L, updatedAt = 100L)
        val (vaultEnv, vaultKey) = VaultCrypto.encryptVault(rootKey, vault)

        val folder = Folder(id = "f1", vaultId = "v1", name = "Work", createdAt = 101L, updatedAt = 101L)
        val (folderEnv, folderKey) = VaultCrypto.encryptFolder(vaultKey, folder)

        val item = VaultItem(
            id = "i1",
            vaultId = "v1",
            folderId = "f1",
            title = "GitHub",
            note = "Super secret note",
            content = ItemContent.Login(
                email = "me@example.com",
                password = "S3cur3!Password#99",
                websites = listOf("https://github.com"),
                totpUri = "otpauth://totp/GitHub:me?secret=JBSWY3DPEHPK3PXP&issuer=GitHub"
            ),
            createdAt = 102L,
            updatedAt = 102L
        )
        val (itemEnv, itemKey) = VaultCrypto.encryptItem(folderKey, item)

        // Wrong password fails cleanly
        assertThrows(BadAuthTagException::class.java) {
            VaultCrypto.unlockRootKey("wrong-password".toCharArray(), manifest)
        }

        // Right password unlocks full chain
        val unlockedRoot = VaultCrypto.unlockRootKey("correct-horse-battery-staple".toCharArray(), manifest)
        val (decVault, decVaultKey) = VaultCrypto.decryptVault(unlockedRoot, vaultEnv)
        val (decFolder, decFolderKey) = VaultCrypto.decryptFolder(decVaultKey, folderEnv)
        val (decItem, _) = VaultCrypto.decryptItem(decFolderKey, itemEnv)

        assertEquals(vault, decVault)
        assertEquals(folder, decFolder)
        assertEquals(item, decItem)

        // Domain-separated AAD check: decrypting itemKey ciphertext under VaultKey tag must fail
        assertThrows(BadAuthTagException::class.java) {
            AesGcmCipher.decrypt(
                decFolderKey,
                Base64Codec.decode(itemEnv.wrappedItemKeyBase64),
                EncryptionTag.VaultKey
            )
        }

        rootKey.clear()
        vaultKey.clear()
        folderKey.clear()
        itemKey.clear()
    }

    @Test
    fun `chunked attachment encryption roundtrips binary data`() {
        val (_, rootKey) = VaultCrypto.initializeVaultSystem("pw".toCharArray(), fastTestKdf())
        val itemKey = com.passforge.core.crypto.EncryptionKey.generate()
        val payload = ByteArray(VaultCrypto.ATTACHMENT_CHUNK_BYTES + 512) { (it % 251).toByte() }

        val (meta, chunks) = VaultCrypto.encryptAttachmentBytes(itemKey, "keys.bin", "application/octet-stream", payload)
        assertEquals(2, chunks.size)
        val decrypted = VaultCrypto.decryptAttachmentBytes(itemKey, meta, chunks)
        assertArrayEquals(payload, decrypted)

        rootKey.clear()
        itemKey.clear()
    }

    @Test
    fun `totp engine matches rfc6238 test vector`() {
        // RFC 6238 SHA1 secret "12345678901234567890" -> Base32 "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
        val spec = TotpSpec(
            secretBase32 = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ",
            algorithm = TotpAlgorithm.SHA1,
            digits = 8,
            periodSeconds = 30
        )
        val codeAt59 = TotpEngine.generateCode(spec, epochSeconds = 59L)
        assertEquals("94287082", codeAt59.code)

        val uri = "otpauth://totp/Example:alice@google.com?secret=JBSWY3DPEHPK3PXP&issuer=Example&digits=6&period=30"
        val parsed = TotpEngine.parseInput(uri).getOrThrow()
        assertEquals("Example", parsed.issuer)
        assertEquals(6, parsed.digits)
    }

    @Test
    fun `generators produce valid passwords passphrases usernames aliases and ssh keys`() {
        val pw = PasswordGenerator.generateRandom(RandomPasswordOptions(length = 24, includeUppercase = true, includeNumbers = true, includeSymbols = true))
        assertEquals(24, pw.length)

        val phrase = PasswordGenerator.generatePassphrase(PassphraseOptions(wordCount = 5))
        assertEquals(5, phrase.split("-").size)

        val user = UsernameGenerator.generateUsername()
        assertTrue(user.contains("."))

        val alias = UsernameGenerator.generateAliasEmail("Shopping", "mybox.org")
        assertTrue(alias.startsWith("shopping.") && alias.endsWith("@mybox.org"))

        val ed = SshKeyGenerator.generate(SshKeyType.Ed25519, "test@passforge")
        assertTrue(ed.publicKey.startsWith("ssh-ed25519 "))
        assertTrue(ed.privateKeyPem.contains("OPENSSH PRIVATE KEY"))
        assertTrue(ed.fingerprint.startsWith("SHA256:"))
    }

    @Test
    fun `security analyzer flags weak reused missing 2fa and parses hibp`() {
        val items = listOf(
            VaultItem(
                id = "1", vaultId = "v1", title = "WeakSite",
                content = ItemContent.Login(email = "a@b.com", password = "password"),
                createdAt = 1L, updatedAt = 1L
            ),
            VaultItem(
                id = "2", vaultId = "v1", title = "DupSite",
                content = ItemContent.Login(email = "c@d.com", password = "password"),
                createdAt = 1L, updatedAt = 1L
            ),
            VaultItem(
                id = "3", vaultId = "v1", title = "Strong2FA",
                content = ItemContent.Login(
                    email = "e@f.com",
                    password = "G7#mK9!qP2@xZ4&vL8",
                    totpUri = "otpauth://totp/Strong?secret=JBSWY3DPEHPK3PXP"
                ),
                createdAt = 1L, updatedAt = 1L
            ),
            VaultItem(
                id = "4", vaultId = "v1", title = "Excluded",
                content = ItemContent.Login(email = "x@y.com", password = "123"),
                exclusions = setOf(SecurityCheckExclusion.SkipWeakPassword, SecurityCheckExclusion.SkipMissing2fa),
                createdAt = 1L, updatedAt = 1L
            )
        )
        val report = SecurityAnalyzer.analyze(items)
        assertEquals(2, report.vulnerableItems.size)
        assertEquals(1, report.reusedGroups.size)
        assertEquals(2, report.missing2faItems.size)
        assertEquals(1, report.excludedItems.size)
        assertEquals(PasswordScore.Strong, PasswordStrengthAnalyzer.score("G7#mK9!qP2@xZ4&vL8"))

        val hibpCount = SecurityAnalyzer.parseHibpRangeResponse("0018A45C4D1DEF81644B54AB7F969B88D65:21\n00D4F6E8FA6EECAD2A3AA415EEC418D38EC:42", "00D4F6E8FA6EECAD2A3AA415EEC418D38EC")
        assertEquals(42, hibpCount)
    }

    @Test
    fun `encrypted git sync pushes only ciphertext and merges across devices`() {
        val bareDir = Files.createTempDirectory("pf-bare-git").toFile()
        val device1Dir = Files.createTempDirectory("pf-dev1-git").toFile()
        val device2Dir = Files.createTempDirectory("pf-dev2-git").toFile()
        try {
            Git.init().setBare(true).setDirectory(bareDir).setInitialBranch("main").call().close()

            val (manifest, rootKey) = VaultCrypto.initializeVaultSystem("git-master-pw".toCharArray(), fastTestKdf())
            val vault = Vault(id = "v1", name = "PrivateVault", isPrimary = true, createdAt = 10L, updatedAt = 10L)
            val (vaultEnv, vaultKey) = VaultCrypto.encryptVault(rootKey, vault)
            val secretTitle = "TopSecretBankTitle"
            val secretPass = "UltraSecretBankPassword!42"
            val item = VaultItem(
                id = "item-bank",
                vaultId = "v1",
                title = secretTitle,
                content = ItemContent.Login(username = "alice", password = secretPass),
                createdAt = 11L,
                updatedAt = 11L
            )
            val (itemEnv, _) = VaultCrypto.encryptItem(vaultKey, item)

            val config = GitSyncConfig(remoteUrl = bareDir.toURI().toString(), branch = "main")
            val sync1 = GitSyncEngine.syncWithRemote(
                repoDir = device1Dir,
                localSnapshot = EncryptedSyncSnapshot(
                    manifest = manifest,
                    vaults = listOf(vaultEnv),
                    folders = emptyList(),
                    items = listOf(itemEnv)
                ),
                config = config
            ).getOrThrow()

            assertTrue(sync1.pushedFiles > 0)

            // Verify no plaintext leaked into any committed file in device1Dir
            device1Dir.walkTopDown().filter { it.isFile && !it.path.contains(".git") }.forEach { f ->
                val text = f.readText()
                assertFalse("Plaintext title leaked in ${f.name}", text.contains(secretTitle))
                assertFalse("Plaintext password leaked in ${f.name}", text.contains(secretPass))
                assertFalse("Plaintext vault name leaked in ${f.name}", text.contains("PrivateVault"))
            }

            // Second device syncs from bare repo with empty local snapshot
            val sync2 = GitSyncEngine.syncWithRemote(
                repoDir = device2Dir,
                localSnapshot = EncryptedSyncSnapshot(manifest, emptyList(), emptyList(), emptyList()),
                config = config
            ).getOrThrow()

            assertEquals(1, sync2.mergedSnapshot.vaults.size)
            assertEquals(1, sync2.mergedSnapshot.items.size)

            val unlockedRoot2 = VaultCrypto.unlockRootKey("git-master-pw".toCharArray(), sync2.mergedSnapshot.manifest)
            val (decVault2, decVaultKey2) = VaultCrypto.decryptVault(unlockedRoot2, sync2.mergedSnapshot.vaults.single())
            val (decItem2, _) = VaultCrypto.decryptItem(decVaultKey2, sync2.mergedSnapshot.items.single())
            assertEquals("PrivateVault", decVault2.name)
            assertEquals(secretTitle, decItem2.title)
            assertEquals(secretPass, (decItem2.content as ItemContent.Login).password)
        } finally {
            bareDir.deleteRecursively()
            device1Dir.deleteRecursively()
            device2Dir.deleteRecursively()
        }
    }

    @Test
    fun `encrypted backup and csv import export roundtrip`() {
        val vault = Vault(id = "v1", name = "Main", isPrimary = true, createdAt = 1L, updatedAt = 1L)
        val csv = "name,url,username,password,note,totp\nProton,https://proton.me,u@proton.me,P@ss123!,My note,otpauth://totp/Proton?secret=JBSWY3DPEHPK3PXP"
        val imported = ImportExportEngine.importCsv(csv, "v1", nowMillis = 2L)
        assertEquals(1, imported.size)
        val login = imported.single().content as ItemContent.Login
        assertEquals("u@proton.me", login.email)

        val backupText = ImportExportEngine.exportEncrypted(
            PlainBackupBundle(exportedAt = 5L, vaults = listOf(vault), folders = emptyList(), items = imported),
            "backup-pw".toCharArray()
        )
        assertFalse(backupText.contains("P@ss123!"))
        val restored = ImportExportEngine.importEncrypted(backupText, "backup-pw".toCharArray()).getOrThrow()
        assertEquals(1, restored.items.size)
        assertEquals("Proton", restored.items.single().title)
    }

    @Test
    fun `manual git push handles remote readme init and unpushed local commits`() {
        val bareDir = Files.createTempDirectory("pf-bare-readme").toFile()
        val seedDir = Files.createTempDirectory("pf-seed-git").toFile()
        val deviceDir = Files.createTempDirectory("pf-device-git").toFile()
        val verifyDir = Files.createTempDirectory("pf-verify-git").toFile()
        try {
            Git.init().setBare(true).setDirectory(bareDir).setInitialBranch("main").call().close()
            // Simulate a GitHub repo initialized with a README.md commit (unrelated history)
            Git.init().setDirectory(seedDir).setInitialBranch("main").call().use { seedGit ->
                seedGit.repository.config.apply {
                    setString("remote", "origin", "url", bareDir.toURI().toString())
                    save()
                }
                File(seedDir, "README.md").writeText("# Private PassForge Vault\n")
                seedGit.add().addFilepattern("README.md").call()
                seedGit.commit().setAuthor("Init", "init@local").setMessage("Initial README").call()
                seedGit.push().setRemote("origin").call()
            }

            val (manifest, rootKey) = VaultCrypto.initializeVaultSystem("push-pw".toCharArray(), fastTestKdf())
            val vault = Vault(id = "v1", name = "Main", isPrimary = true, createdAt = 10L, updatedAt = 10L)
            val (vaultEnv, vaultKey) = VaultCrypto.encryptVault(rootKey, vault)
            val item1 = VaultItem(
                id = "i1",
                vaultId = "v1",
                title = "Bank",
                content = ItemContent.Login(username = "u1", password = "SecretPush#1"),
                createdAt = 11L,
                updatedAt = 11L
            )
            val (itemEnv1, _) = VaultCrypto.encryptItem(vaultKey, item1)
            val config = GitSyncConfig(remoteUrl = bareDir.toURI().toString(), branch = "main")

            // Push succeeds cleanly on top of README.md commit
            val res1 = GitSyncEngine.syncWithRemote(
                repoDir = deviceDir,
                localSnapshot = EncryptedSyncSnapshot(manifest, listOf(vaultEnv), emptyList(), listOf(itemEnv1)),
                config = config
            ).getOrThrow()
            assertTrue(res1.pushedFiles > 0)

            // Update item + create second item, then verify push carries both changes to remote
            val item2 = VaultItem(
                id = "i2",
                vaultId = "v1",
                title = "Email",
                content = ItemContent.Login(username = "u2", password = "SecretPush#2"),
                createdAt = 20L,
                updatedAt = 20L
            )
            val (itemEnv1Updated, _) = VaultCrypto.encryptItem(vaultKey, item1.copy(title = "Bank Updated", updatedAt = 21L))
            val (itemEnv2, _) = VaultCrypto.encryptItem(vaultKey, item2)
            val res2 = GitSyncEngine.syncWithRemote(
                repoDir = deviceDir,
                localSnapshot = EncryptedSyncSnapshot(
                    manifest,
                    listOf(vaultEnv),
                    emptyList(),
                    listOf(itemEnv1Updated, itemEnv2)
                ),
                config = config
            ).getOrThrow()
            assertTrue(res2.pushedFiles > 0)

            val cloned = GitSyncEngine.cloneSnapshot(verifyDir, config).getOrThrow()
            assertEquals(2, cloned.items.size)
            val (_, decVKey) = VaultCrypto.decryptVault(rootKey, cloned.vaults.single())
            val titles = cloned.items.map { VaultCrypto.decryptItem(decVKey, it).first.title }.toSet()
            assertEquals(setOf("Bank Updated", "Email"), titles)
        } finally {
            bareDir.deleteRecursively()
            seedDir.deleteRecursively()
            deviceDir.deleteRecursively()
            verifyDir.deleteRecursively()
        }
    }
}
