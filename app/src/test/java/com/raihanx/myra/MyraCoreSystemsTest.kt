package com.raihanx.myra

import com.raihanx.myra.automation.command.CommandParser
import com.raihanx.myra.automation.command.JarvisCommand
import com.raihanx.myra.devstudio.security.WorkspaceGuard
import com.raihanx.myra.updater.UpdateMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MyraCoreSystemsTest {

    @Test
    fun parsesYouTubeSkipAndSeekCommands() {
        val skipVideo = CommandParser.parse("MYRA, video skip kor")
        assertTrue(skipVideo.command is JarvisCommand.NextMedia)

        val skipAd = CommandParser.parse("Hey Myra skip this ad")
        assertTrue(skipAd.command is JarvisCommand.SkipYouTubeAd)

        val seekForward = CommandParser.parse("skip 20 seconds")
        assertTrue(seekForward.command is JarvisCommand.SeekYouTube)
        assertEquals(20, (seekForward.command as JarvisCommand.SeekYouTube).secondsDelta)

        val seekBack = CommandParser.parse("rewind 15 seconds")
        assertTrue(seekBack.command is JarvisCommand.SeekYouTube)
        assertEquals(-15, (seekBack.command as JarvisCommand.SeekYouTube).secondsDelta)
    }

    @Test
    fun parsesDeveloperStudioVoiceCommands() {
        val createApp = CommandParser.parse("MYRA, create a premium music player Android application")
        assertTrue(createApp.command is JarvisCommand.DevCreateAndroidApp)

        val createWeb = CommandParser.parse("MYRA, create a premium 3D animated gaming website")
        assertTrue(createWeb.command is JarvisCommand.DevCreateWebsite)

        val buildApk = CommandParser.parse("MYRA, build the APK")
        assertTrue(buildApk.command is JarvisCommand.DevBuildApk)

        val resume = CommandParser.parse("MYRA, continue yesterday's project")
        assertTrue(resume.command is JarvisCommand.DevOpenProject)
    }

    @Test
    fun enforcesOfficialGitHubUpdateSourceAllowlist() {
        assertTrue(
            UpdateMetadata.isTrustedGitHubUrl(
                "https://github.com/raihanpervej4/MYRA/releases/download/v2.1.0/myra-release.apk"
            )
        )
        assertTrue(
            UpdateMetadata.isTrustedGitHubUrl(
                "https://api.github.com/repos/raihanpervej4/MYRA/releases/latest"
            )
        )
        assertFalse(
            UpdateMetadata.isTrustedGitHubUrl(
                "https://github.com/otheruser/MYRA/releases/download/v2.1.0/fake.apk"
            )
        )
        assertFalse(
            UpdateMetadata.isTrustedGitHubUrl("http://github.com/raihanpervej4/MYRA/releases/download/v1/a.apk")
        )
    }

    @Test
    fun enforcesWorkspacePathSandboxingAndDestructiveCommandChecks() {
        val root = File("/tmp/myra_test_workspace")
        assertTrue(WorkspaceGuard.resolveSafeFile(root, "app/src/MainActivity.kt") != null)
        assertTrue(WorkspaceGuard.resolveSafeFile(root, "../../etc/passwd") == null)
        assertTrue(WorkspaceGuard.requiresUserConfirmation("rm -rf /"))
        assertFalse(WorkspaceGuard.requiresUserConfirmation("./gradlew assembleDebug"))
    }
}
