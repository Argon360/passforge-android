package com.passforge.cli

import com.passforge.core.domain.ItemContent
import com.passforge.core.sync.GitSyncConfig
import org.eclipse.jgit.api.Git
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PassForgeCliTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `cli initializes vault adds tagged login and syncs over bare git remote`() {
        val vaultDir = tmp.newFolder("vault-cli")
        val remoteDir = tmp.newFolder("remote.git")
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remoteDir).call().close()

        val engine = PassForgeCliEngine(vaultDir)
        val pw = "CliMaster!2026".toCharArray()
        engine.initVault(pw)

        val added = engine.addLogin(
            masterPassword = pw,
            title = "GitHub Dev",
            username = "argon",
            email = "argon@example.com",
            url = "https://github.com",
            totpUri = "JBSWY3DPEHPK3PXP",
            tags = listOf("dev", "git")
        )
        assertEquals("GitHub Dev", added.title)

        val syncMsg = engine.syncRemote(GitSyncConfig(remoteUrl = remoteDir.toURI().toString()))
        assertTrue(syncMsg.contains("Synced:"))

        // Clone / read from a second workspace directory simulating a second machine
        val secondDir = tmp.newFolder("vault-second")
        val secondEngine = PassForgeCliEngine(secondDir)
        val cloned = com.passforge.core.sync.GitSyncEngine.cloneSnapshot(
            secondDir,
            GitSyncConfig(remoteUrl = remoteDir.toURI().toString())
        ).getOrThrow()
        assertEquals(1, cloned.items.size)

        val unlocked = secondEngine.unlock("CliMaster!2026".toCharArray())
        assertEquals(1, unlocked.items.size)
        val item = unlocked.items.single()
        assertEquals(listOf("dev", "git"), item.tags)
        assertEquals("argon@example.com", (item.content as ItemContent.Login).email)
    }
}
