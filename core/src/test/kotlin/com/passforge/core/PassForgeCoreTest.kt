package com.passforge.core

import com.passforge.core.alias.AliasRelayConfig
import com.passforge.core.alias.AliasRelayProvider
import com.passforge.core.alias.EmailAliasRelayEngine
import com.passforge.core.crypto.AesGcmCipher
import com.passforge.core.crypto.BadAuthTagException
import com.passforge.core.crypto.Base64Codec
import com.passforge.core.crypto.DomainMatcher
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
import com.passforge.core.passkeys.WebAuthnCodec
import com.passforge.core.security.PasswordScore
import com.passforge.core.security.PasswordStrengthAnalyzer
import com.passforge.core.security.SecurityAnalyzer
import com.passforge.core.sync.EncryptedSyncSnapshot
import com.passforge.core.sync.GitSyncConfig
import com.passforge.core.sync.GitSyncEngine
import com.passforge.core.totp.Base32Codec
import com.passforge.core.totp.TotpAlgorithm
import com.passforge.core.totp.TotpEngine
import com.passforge.core.totp.TotpSpec
import com.passforge.core.transfer.ImportExportEngine
import com.passforge.core.transfer.ImportFormat
import com.passforge.core.transfer.PlainBackupBundle
import com.sun.net.httpserver.HttpServer
import org.eclipse.jgit.api.Git
import org.junit.Assert.assertArrayEquals
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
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

    @Test
    fun `multi format import supports proton zip bitwarden keepass xml 1password and universal csv`() {
        // 1. Proton Pass ZIP export
        val protonJson = """
            {
              "encrypted": false,
              "vaults": {
                "v1": {
                  "name": "Personal",
                  "items": [
                    {
                      "itemId": "p1",
                      "state": 1,
                      "data": {
                        "metadata": {"name": "GitHub Proton", "note": "work account"},
                        "type": "login",
                        "content": {
                          "itemEmail": "dev@example.com",
                          "itemUsername": "devuser",
                          "password": "StrongProton#99",
                          "urls": ["https://github.com"],
                          "totpUri": "otpauth://totp/GitHub?secret=JBSWY3DPEHPK3PXP"
                        },
                        "extraFields": [
                          {"fieldName": "RecoveryPin", "type": "hidden", "data": {"content": "9988"}}
                        ]
                      }
                    },
                    {
                      "itemId": "p2",
                      "state": 1,
                      "data": {
                        "metadata": {"name": "Safe Note", "note": "door code 1234"},
                        "type": "note",
                        "content": {}
                      }
                    }
                  ]
                }
              }
            }
        """.trimIndent()
        val protonZip = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("Proton Pass/data.json"))
                zos.write(protonJson.encodeToByteArray())
                zos.closeEntry()
            }
        }.toByteArray()
        val protonRes = ImportExportEngine.importAuto(protonZip, "v-target", fileName = "proton.zip").getOrThrow()
        assertEquals(ImportFormat.ProtonPassJson, protonRes.format)
        assertEquals(2, protonRes.bundle.items.size)
        val pLogin = protonRes.bundle.items.first().content as ItemContent.Login
        assertEquals("dev@example.com", pLogin.email)
        assertEquals("StrongProton#99", pLogin.password)
        assertEquals(1, pLogin.customFields.size)

        // 2. Bitwarden JSON (folders + login + card + hidden field)
        val bwJson = """
            {
              "encrypted": false,
              "folders": [{"id": "f1", "name": "Finance"}],
              "items": [
                {
                  "type": 1,
                  "folderId": "f1",
                  "name": "Bitwarden Login",
                  "notes": "bw note",
                  "login": {
                    "username": "bw@example.com",
                    "password": "BwPassword!1",
                    "totp": "JBSWY3DPEHPK3PXP",
                    "uris": [{"uri": "https://bitwarden.com"}]
                  },
                  "fields": [{"name": "PIN", "value": "4321", "type": 1}]
                },
                {
                  "type": 3,
                  "name": "Corporate Visa",
                  "card": {"cardholderName": "Alice", "brand": "Visa", "number": "4111111111111111", "expMonth": "12", "expYear": "2029", "code": "999"}
                }
              ]
            }
        """.trimIndent()
        val bwRes = ImportExportEngine.importAuto(bwJson.encodeToByteArray(), "v-target", fileName = "bw.json").getOrThrow()
        assertEquals(ImportFormat.BitwardenJson, bwRes.format)
        assertEquals(1, bwRes.bundle.folders.size)
        assertEquals("Finance", bwRes.bundle.folders.single().name)
        assertEquals(2, bwRes.bundle.items.size)

        // 3. KeePass 2.x XML
        val keepassXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <KeePassFile>
              <Root>
                <Group>
                  <Name>Database</Name>
                  <Group>
                    <Name>Servers</Name>
                    <Entry>
                      <String><Key>Title</Key><Value>Prod SSH</Value></String>
                      <String><Key>UserName</Key><Value>root</Value></String>
                      <String><Key>Password</Key><Value>RootPass#2026</Value></String>
                      <String><Key>URL</Key><Value>ssh://prod.example.com</Value></String>
                      <String><Key>otp</Key><Value>JBSWY3DPEHPK3PXP</Value></String>
                    </Entry>
                  </Group>
                </Group>
              </Root>
            </KeePassFile>
        """.trimIndent()
        val kpRes = ImportExportEngine.importAuto(keepassXml.encodeToByteArray(), "v-target", fileName = "db.xml").getOrThrow()
        assertEquals(ImportFormat.KeePassXml, kpRes.format)
        assertEquals("Servers", kpRes.bundle.folders.single().name)
        assertEquals("Prod SSH", kpRes.bundle.items.single().title)

        // 4. 1Password .1pux export.data inside ZIP
        val onePassData = """
            {
              "accounts": [{
                "vaults": [{
                  "items": [{
                    "categoryUuid": "001",
                    "overview": {"title": "1P Mail", "url": "https://mail.example.com"},
                    "details": {
                      "notesPlain": "1p notes",
                      "loginFields": [
                        {"designation": "username", "value": "one@example.com"},
                        {"designation": "password", "value": "OnePass#88"}
                      ]
                    }
                  }]
                }]
              }]
            }
        """.trimIndent()
        val onePuxZip = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("export.data"))
                zos.write(onePassData.encodeToByteArray())
                zos.closeEntry()
            }
        }.toByteArray()
        val oneRes = ImportExportEngine.importAuto(onePuxZip, "v-target", fileName = "backup.1pux").getOrThrow()
        assertEquals(ImportFormat.OnePassword1Pux, oneRes.format)
        assertEquals("1P Mail", oneRes.bundle.items.single().title)

        // 5. UTF-8 BOM + Semicolon CSV (e.g. KeePass / European Excel / Bitwarden style)
        val semiCsv = "\uFEFFfolder;name;login_uri;login_username;login_password;login_totp;notes\n" +
            "Banking;MyBank;https://bank.local;alice@bank.local;BankSecret!1;JBSWY3DPEHPK3PXP;savings"
        val csvRes = ImportExportEngine.importAuto(semiCsv.encodeToByteArray(), "v-target", fileName = "export.csv").getOrThrow()
        assertEquals(ImportFormat.GenericCsv, csvRes.format)
        assertEquals("Banking", csvRes.bundle.folders.single().name)
        val csvLogin = csvRes.bundle.items.single().content as ItemContent.Login
        assertEquals("alice@bank.local", csvLogin.email)
        assertEquals("BankSecret!1", csvLogin.password)

        // 6. Plain JSON export & auto-import roundtrip + PassForge Encrypted inspection
        val plainJson = ImportExportEngine.exportJson(protonRes.bundle)
        val plainRes = ImportExportEngine.importAuto(plainJson.encodeToByteArray(), "v-target", fileName = "passforge.json").getOrThrow()
        assertEquals(ImportFormat.PassForgeJson, plainRes.format)
        assertEquals(2, plainRes.bundle.items.size)

        val encText = ImportExportEngine.exportEncrypted(protonRes.bundle, "enc-pw".toCharArray())
        assertEquals(ImportFormat.PassForgeEncrypted, ImportExportEngine.inspectNeedsPassword(encText.encodeToByteArray()).getOrThrow())
        val encRes = ImportExportEngine.importAuto(encText.encodeToByteArray(), "v-target", password = "enc-pw").getOrThrow()
        assertEquals(ImportFormat.PassForgeEncrypted, encRes.format)
        assertEquals(2, encRes.bundle.items.size)

        // 7. Binary .kdbx fails cleanly with actionable message rather than crashing
        val fakeKdbx = byteArrayOf(0x03.toByte(), 0xD9.toByte(), 0xA2.toByte(), 0x9A.toByte(), 0x67, 0xFB.toByte(), 0x4B, 0xB5.toByte())
        val kdbxRes = ImportExportEngine.importAuto(fakeKdbx, "v-target", fileName = "vault.kdbx")
        assertTrue(kdbxRes.isFailure)
        assertTrue(kdbxRes.exceptionOrNull()?.message?.contains("KeePass XML") == true)
    }

    @Test
    fun `webauthn codec creates cbor passkey registration and verifies es256 assertion`() {
        val createJson = """
            {
              "rp": {"id": "example.com", "name": "Example Corp"},
              "user": {"id": "dXNlci0x", "name": "alice@example.com", "displayName": "Alice"},
              "challenge": "Y2hhbGxlbmdlLTEyMzQ"
            }
        """.trimIndent()
        val parsedCreate = WebAuthnCodec.parseCreateRequestJson(createJson)
        val (record, regJson) = WebAuthnCodec.createRegistration(
            req = parsedCreate,
            origin = "https://example.com",
            callingPackageName = "com.android.chrome"
        )
        assertEquals("example.com", record.rpId)
        assertTrue(regJson.contains("attestationObject"))
        assertTrue(regJson.contains("authenticatorData"))

        val getJson = """
            {
              "rpId": "example.com",
              "challenge": "YXNzZXJ0LWNoYWxsZW5nZQ",
              "allowCredentials": [{"type": "public-key", "id": "${record.credentialId}"}]
            }
        """.trimIndent()
        val parsedGet = WebAuthnCodec.parseGetRequestJson(getJson)
        assertTrue(record.credentialId in parsedGet.allowedCredentialIds)

        val (updatedRecord, authJson) = WebAuthnCodec.createAssertion(
            record = record,
            challengeBase64Url = parsedGet.challengeBase64Url,
            origin = "https://example.com",
            callingPackageName = "com.android.chrome"
        )
        assertEquals(1L, updatedRecord.signCount)

        val authRespObj = PassForgeJson.parseToJsonElement(authJson)
            .let { (it as kotlinx.serialization.json.JsonObject)["response"] as kotlinx.serialization.json.JsonObject }
        val authData = WebAuthnCodec.b64UrlDecode(
            (authRespObj["authenticatorData"] as kotlinx.serialization.json.JsonPrimitive).content
        )
        val clientDataBytes = WebAuthnCodec.b64UrlDecode(
            (authRespObj["clientDataJSON"] as kotlinx.serialization.json.JsonPrimitive).content
        )
        val sig = WebAuthnCodec.b64UrlDecode(
            (authRespObj["signature"] as kotlinx.serialization.json.JsonPrimitive).content
        )
        val clientDataHash = MessageDigest.getInstance("SHA-256").digest(clientDataBytes)
        assertTrue(WebAuthnCodec.verifyAssertionSignature(record.publicKeySpkiBase64, authData, clientDataHash, sig))
    }

    @Test
    fun `email alias relays provision and toggle real forwarding rules`() {
        var slEnabled = true
        var cfEnabled = true
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/user_info") { ex ->
            val body = """{"name":"Alice","email":"alice@real.org"}""".encodeToByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/api/alias/random/new") { ex ->
            val body = """{"id":"42","email":"shop.x1y2@sl.local","enabled":true,"mailboxes":[{"email":"alice@real.org"}]}""".encodeToByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/api/aliases/42/toggle") { ex ->
            slEnabled = !slEnabled
            val body = """{"enabled":$slEnabled}""".encodeToByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/api/aliases/42") { ex ->
            val body = """{"id":"42","enabled":$slEnabled}""".encodeToByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/api/v1/aliases") { ex ->
            val body = """{"data":{"id":"addy-9","email":"shop@you.anonaddy.com","active":true}}""".encodeToByteArray()
            ex.sendResponseHeaders(201, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/api/v1/active-aliases/addy-9") { ex ->
            ex.sendResponseHeaders(204, -1)
        }
        server.createContext("/client/v4/zones/z1/email/routing/rules/cf-7") { ex ->
            val raw = ex.requestBody.readBytes().decodeToString()
            if (ex.requestMethod == "PUT" && raw.contains("\"enabled\":false")) cfEnabled = false
            val body = """{"success":true,"result":{"id":"cf-7","name":"PassForge","enabled":$cfEnabled,"matchers":[],"actions":[]}}""".encodeToByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/client/v4/zones/z1/email/routing/rules") { ex ->
            val body = """{"success":true,"result":{"id":"cf-7","enabled":true}}""".encodeToByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"

            val slCfg = AliasRelayConfig(AliasRelayProvider.SimpleLogin, apiToken = "sl-key", baseUrl = base)
            assertTrue(EmailAliasRelayEngine.testConnection(slCfg).getOrThrow().contains("Alice"))
            val slCreated = EmailAliasRelayEngine.createAlias(slCfg, "shop", "alias.local").getOrThrow()
            assertEquals("shop.x1y2@sl.local", slCreated.email)
            assertEquals(false, EmailAliasRelayEngine.setAliasEnabled(slCfg, "42", false).getOrThrow())

            val addyCfg = AliasRelayConfig(AliasRelayProvider.AddyIo, apiToken = "addy-key", baseUrl = base, zoneOrDomain = "you.anonaddy.com")
            val addyCreated = EmailAliasRelayEngine.createAlias(addyCfg, "shop", "alias.local").getOrThrow()
            assertEquals("shop@you.anonaddy.com", addyCreated.email)
            assertEquals(false, EmailAliasRelayEngine.setAliasEnabled(addyCfg, "addy-9", false).getOrThrow())

            val cfCfg = AliasRelayConfig(
                AliasRelayProvider.Cloudflare,
                apiToken = "cf-tok",
                baseUrl = base,
                zoneOrDomain = "z1|mail.example.org",
                forwardToEmail = "inbox@real.org"
            )
            val cfCreated = EmailAliasRelayEngine.createAlias(cfCfg, "bank", "alias.local").getOrThrow()
            assertTrue(cfCreated.email.endsWith("@mail.example.org"))
            assertEquals("cf-7", cfCreated.remoteId)
            assertEquals(false, EmailAliasRelayEngine.setAliasEnabled(cfCfg, "cf-7", false).getOrThrow())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `domain matcher rejects substring spoofing and handles ports and android origins`() {
        assertEquals("chase.com", DomainMatcher.extractHost("https://www.Chase.com:8443/login?next=/home"))
        assertEquals("localhost", DomainMatcher.extractHost("http://localhost:8080/auth"))
        assertEquals(null, DomainMatcher.extractHost("   "))

        assertTrue(DomainMatcher.hostsMatch("https://chase.com", "chase.com"))
        assertTrue(DomainMatcher.hostsMatch("https://secure.chase.com/signin", "chase.com"))
        assertTrue(DomainMatcher.hostsMatch("chase.com", "www.mobile.chase.com"))

        // Critical spoofing cases that substring `.contains` used to allow
        assertFalse(DomainMatcher.hostsMatch("https://evil-chase.com", "chase.com"))
        assertFalse(DomainMatcher.hostsMatch("https://chase.com.attacker.org", "chase.com"))
        assertFalse(DomainMatcher.hostsMatch("https://notgithub.com", "github.com"))
        assertFalse(DomainMatcher.hostsMatch("android:apk-key-hash:abc123", "android"))
    }

    @Test
    fun `json null fields do not crash bitwarden proton 1password or webauthn parsers`() {
        val bwNullJson = """
            {
              "encrypted": false,
              "folders": [{"id": null, "name": null}],
              "items": [
                {
                  "type": 1,
                  "folderId": null,
                  "name": "Null Fields Login",
                  "notes": null,
                  "login": {
                    "username": "user@example.com",
                    "password": "Pass#123",
                    "totp": null,
                    "uris": [{"uri": null}, {"uri": "https://example.com"}]
                  },
                  "card": null
                },
                {
                  "type": 3,
                  "name": null,
                  "card": {"cardholderName": null, "brand": null, "number": "4111", "expMonth": null, "expYear": null, "code": null}
                }
              ]
            }
        """.trimIndent()
        val bwRes = ImportExportEngine.importAuto(bwNullJson.encodeToByteArray(), "v1", fileName = "bw.json").getOrThrow()
        assertEquals(2, bwRes.bundle.items.size)

        val protonNullJson = """
            {"vaults":{"v":{"name":"Main","items":[{"itemId":"p1","state":1,"data":{"metadata":{"name":"Proton Null","note":null},"type":"login","content":{"itemEmail":"p@e.co","itemUsername":null,"password":"Pw1","urls":[null,"https://p.co"]}}}]}}}
        """.trimIndent()
        val pRes = ImportExportEngine.importAuto(protonNullJson.encodeToByteArray(), "v1", fileName = "proton.json").getOrThrow()
        assertEquals("Proton Null", pRes.bundle.items.single().title)

        val onePuxNull = """
            {"accounts":[{"vaults":[{"items":[{"categoryUuid":"001","overview":null,"details":null},{"categoryUuid":"001","overview":{"title":"Real 1P","url":null},"details":{"notesPlain":null,"loginFields":[{"designation":"username","value":"u1"},{"designation":"password","value":null}]}}]}]}]}
        """.trimIndent()
        val zipBytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("export.data"))
                zos.write(onePuxNull.encodeToByteArray())
                zos.closeEntry()
            }
        }.toByteArray()
        val oneRes = ImportExportEngine.importAuto(zipBytes, "v1", fileName = "nulls.1pux").getOrThrow()
        assertEquals(2, oneRes.bundle.items.size)

        val getReqWithNullAllow = """{"rpId":"example.com","challenge":"Y2hhbA","allowCredentials":null}"""
        val parsedGet = WebAuthnCodec.parseGetRequestJson(getReqWithNullAllow)
        assertTrue(parsedGet.allowedCredentialIds.isEmpty())

        // 1-column plain text should not be misparsed as a 1-column CSV
        val plainTxt = "just some random text\nanother line without delimiters".encodeToByteArray()
        assertTrue(ImportExportEngine.importAuto(plainTxt, "v1", fileName = "notes.txt").isFailure)
    }

    @Test
    fun `totp spaces in uri high digit modulus and descending password runs work accurately`() {
        val spacedUri = "otpauth://totp/My Service:alice@example.com?secret=JBSWY3DPEHPK3PXP&issuer=My Service&digits=9"
        val spec = TotpEngine.parseInput(spacedUri).getOrThrow()
        assertEquals("My Service", spec.issuer)
        assertEquals(9, spec.digits)
        val code = TotpEngine.generateCode(spec, epochSeconds = 59L)
        assertEquals(9, code.code.length)

        // Parsing absurd digits (>9) falls back safely, and direct TotpSpec clamping avoids Int overflow
        val parsedFallback = TotpEngine.parseInput("otpauth://totp/Acme:u?secret=JBSWY3DPEHPK3PXP&digits=15").getOrThrow()
        assertEquals(6, parsedFallback.digits)
        val clampedCode = TotpEngine.generateCode(TotpSpec(secretBase32 = "JBSWY3DPEHPK3PXP", digits = 15), epochSeconds = 59L)
        assertEquals(9, clampedCode.code.length)

        // Descending character runs should be flagged just like ascending ones
        assertEquals(PasswordScore.Vulnerable, PasswordStrengthAnalyzer.score("87654321!Aa"))
        assertEquals(PasswordScore.Vulnerable, PasswordStrengthAnalyzer.score("hgfedcba!9Z"))
    }

    @Test
    fun `hibp check fails explicitly on http error or unreachable host and parses matches`() {
        val testPw = "password123"
        val sha1Suffix = MessageDigest.getInstance("SHA-1")
            .digest(testPw.encodeToByteArray())
            .joinToString("") { "%02X".format(it) }
            .substring(5)

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/ok") { ex ->
            val body = "$sha1Suffix:54321\n00000000000000000000000000000000000:2".encodeToByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/ratelimit") { ex ->
            ex.sendResponseHeaders(429, -1)
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            assertEquals(54321, SecurityAnalyzer.checkPasswordPwnedCount(testPw, "$base/ok").getOrThrow())
            val rateLimited = SecurityAnalyzer.checkPasswordPwnedCount(testPw, "$base/ratelimit")
            assertTrue(rateLimited.isFailure)
        } finally {
            server.stop(0)
        }
        val unreachable = SecurityAnalyzer.checkPasswordPwnedCount(testPw, "http://127.0.0.1:1/range")
        assertTrue(unreachable.isFailure)
    }

    @Test
    fun `google authenticator migration decoder watchtower single item share and conflict detection`() {
        // 1. Build a real otpauth-migration protobuf payload:
        // field 1 (OtpParameters): secret="Hello!" (Base32 JBSWY3DPEBLW64TMMQ), name="alice@acme.io", issuer="Acme", alg=1(SHA1), digits=1(6), type=2(TOTP)
        val secretBytes = "HelloWorld!".encodeToByteArray()
        val expectedB32 = Base32Codec.encode(secretBytes)
        val paramBytes = ByteArrayOutputStream().apply {
            fun writeLenField(fieldNo: Int, data: ByteArray) {
                write((fieldNo shl 3) or 2)
                write(data.size)
                write(data)
            }
            fun writeVarintField(fieldNo: Int, value: Int) {
                write((fieldNo shl 3) or 0)
                write(value)
            }
            writeLenField(1, secretBytes)
            writeLenField(2, "alice@acme.io".encodeToByteArray())
            writeLenField(3, "Acme".encodeToByteArray())
            writeVarintField(4, 1) // SHA1
            writeVarintField(5, 1) // 6 digits
            writeVarintField(6, 2) // TOTP
        }.toByteArray()
        val payloadBytes = ByteArrayOutputStream().apply {
            write((1 shl 3) or 2)
            write(paramBytes.size)
            write(paramBytes)
        }.toByteArray()
        val b64 = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(payloadBytes)
        val decodedEntries = TotpEngine.parseOtpAuthOrMigration("otpauth-migration://offline?data=$b64").getOrThrow()
        assertEquals(1, decodedEntries.size)
        assertEquals(expectedB32, decodedEntries.single().secretBase32)
        assertEquals("Acme", decodedEntries.single().issuer)
        assertEquals(TotpAlgorithm.SHA1, decodedEntries.single().algorithm)

        // 2. Watchtower: expiring card, expiring date field, stale password
        val fixedNow = 1_796_000_000_000L // ~Nov 2026 UTC
        val vault = Vault("v1", "Personal", isPrimary = true, createdAt = 1L, updatedAt = 1L)
        val expiredCard = VaultItem(
            id = "c1",
            vaultId = "v1",
            title = "Expired Card",
            content = ItemContent.CreditCard(cardHolder = "Alice", number = "4111111111111111", expirationDate = "01/25"),
            createdAt = fixedNow,
            updatedAt = fixedNow
        )
        val dueNote = VaultItem(
            id = "d1",
            vaultId = "v1",
            title = "API Token",
            content = ItemContent.Note(
                text = "prod key",
                customFields = listOf(CustomField("cf1", "Expires", CustomFieldType.Date, dateEpochMillis = fixedNow + 5L * 86_400_000L))
            ),
            createdAt = fixedNow,
            updatedAt = fixedNow
        )
        val staleLogin = VaultItem(
            id = "s1",
            vaultId = "v1",
            title = "Legacy Portal",
            content = ItemContent.Login(email = "u@old.io", password = "V!ryStr0ngP@ssword#2025!"),
            tags = listOf("work", "infra"),
            requireAuthPrompt = true,
            createdAt = fixedNow - 220L * 86_400_000L,
            updatedAt = fixedNow - 220L * 86_400_000L
        )
        val watchReport = SecurityAnalyzer.analyze(listOf(expiredCard, dueNote, staleLogin), nowMillis = fixedNow)
        assertEquals(1, watchReport.expiringCards.size)
        assertEquals(1, watchReport.expiringDates.size)
        assertEquals(1, watchReport.stalePasswords.size)

        // 3. Single-item encrypted share round-trip preserves tags and requireAuthPrompt
        val singleEnc = ImportExportEngine.exportSingleItemEncrypted(vault, staleLogin, "SharePass!1".toCharArray())
        val sharedBundle = ImportExportEngine.importEncrypted(singleEnc, "SharePass!1".toCharArray()).getOrThrow()
        assertEquals(1, sharedBundle.items.size)
        assertEquals(listOf("work", "infra"), sharedBundle.items.single().tags)
        assertTrue(sharedBundle.items.single().requireAuthPrompt)

        // 4. Sync conflict detection triggers when both local and remote edited after lastSyncAt
        val (manifest, rk) = VaultCrypto.initializeVaultSystem("Master!123".toCharArray())
        val (vEnv, vKey) = VaultCrypto.encryptVault(rk, vault)
        val localMod = VaultCrypto.encryptItem(vKey, staleLogin.copy(updatedAt = 2_000L)).first
        val remoteMod = VaultCrypto.encryptItem(vKey, staleLogin.copy(title = "Remote Edit", updatedAt = 2_100L)).first
        val conflicts = GitSyncEngine.detectItemConflicts(
            local = EncryptedSyncSnapshot(
                manifest,
                listOf(vEnv),
                emptyList(),
                listOf(localMod)
            ),
            remote = EncryptedSyncSnapshot(
                manifest,
                listOf(vEnv),
                emptyList(),
                listOf(remoteMod)
            ),
            lastSyncAt = 1_000L
        )
        assertEquals(1, conflicts.size)
        assertEquals(staleLogin.id, conflicts.single().itemId)
    }

    @Test
    fun `regression checks for cr csv yyyy-mm card expiry migration plus and stale sync cleanup`() {
        // 1. Standalone \r CSV line endings & UTF-16 ZIP support
        val crCsv = "title,url,username,password\rSiteA,https://a.example,alice,PassA#1\rSiteB,https://b.example,bob,PassB#2"
        val csvItems = ImportExportEngine.importCsv(crCsv, "v1", nowMillis = 100L)
        assertEquals(2, csvItems.size)
        assertEquals("SiteB", csvItems[1].title)

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("export.csv"))
            zos.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
            zos.write(crCsv.toByteArray(Charsets.UTF_16LE))
            zos.closeEntry()
        }
        val zipRes = ImportExportEngine.importAuto(baos.toByteArray(), "v1", fileName = "passwords.zip").getOrThrow()
        assertEquals(ImportFormat.GenericCsv, zipRes.format)
        assertEquals(2, zipRes.bundle.items.size)

        // 2. YYYY-MM card expiration recognized by SecurityAnalyzer
        val fixedNow = 1_796_000_000_000L // ~ Nov 2026
        val yyyymmCard = VaultItem(
            id = "c_iso",
            vaultId = "v1",
            title = "Corp Visa",
            content = ItemContent.CreditCard(cardHolder = "Alice", number = "4111111111111111", expirationDate = "2026-12"),
            createdAt = fixedNow,
            updatedAt = fixedNow
        )
        val report = SecurityAnalyzer.analyze(listOf(yyyymmCard), nowMillis = fixedNow)
        assertEquals(1, report.expiringCards.size)

        // 3. Unescaped '+' inside otpauth-migration data parameter
        val secretBytes = "12345678901234567890".encodeToByteArray()
        val otpParam = ByteArrayOutputStream().apply {
            write(0x0A); write(secretBytes.size); write(secretBytes)
            write(0x12); write(4); write("Test".encodeToByteArray())
        }.toByteArray()
        val payload = ByteArrayOutputStream().apply {
            write(0x0A); write(otpParam.size); write(otpParam)
        }.toByteArray()
        val b64WithPlus = Base64Codec.encode(payload)
        val migrationUri = "otpauth-migration://offline?data=$b64WithPlus"
        val specs = TotpEngine.parseOtpAuthOrMigration(migrationUri).getOrThrow()
        assertEquals(1, specs.size)
        assertEquals("Test", specs.single().label)

        // 4. WebAuthnCodec.generatePasskeyRecord + signChallenge
        val generatedPk = WebAuthnCodec.generatePasskeyRecord("passforge.test", "PassForge", "alice@example.com")
        val sig = WebAuthnCodec.signChallenge(generatedPk, "hello".encodeToByteArray())
        assertTrue(sig.isNotEmpty())

        // 5. GitSyncEngine.writeSnapshotToDir cleans stale files from previous snapshot
        val syncDir = Files.createTempDirectory("pf-stale-clean").toFile()
        try {
            val (manifest, rk) = VaultCrypto.initializeVaultSystem("Master!123".toCharArray(), fastTestKdf())
            val v = Vault(id = "v1", name = "V1", isPrimary = true, createdAt = 1L, updatedAt = 1L)
            val (vEnv, vKey) = VaultCrypto.encryptVault(rk, v)
            val i1 = VaultItem(id = "i1", vaultId = "v1", title = "Keep", content = ItemContent.Note("a"), createdAt = 1L, updatedAt = 1L)
            val i2 = VaultItem(id = "i2", vaultId = "v1", title = "Remove", content = ItemContent.Note("b"), createdAt = 1L, updatedAt = 1L)
            val (e1, _) = VaultCrypto.encryptItem(vKey, i1)
            val (e2, _) = VaultCrypto.encryptItem(vKey, i2)
            GitSyncEngine.writeSnapshotToDir(syncDir, EncryptedSyncSnapshot(manifest, listOf(vEnv), emptyList(), listOf(e1, e2)))
            assertTrue(File(syncDir, "items/i2.enc.json").exists())

            GitSyncEngine.writeSnapshotToDir(syncDir, EncryptedSyncSnapshot(manifest, listOf(vEnv), emptyList(), listOf(e1)))
            assertFalse(File(syncDir, "items/i2.enc.json").exists())
            assertTrue(File(syncDir, "items/i1.enc.json").exists())
        } finally {
            syncDir.deleteRecursively()
        }
    }
}
