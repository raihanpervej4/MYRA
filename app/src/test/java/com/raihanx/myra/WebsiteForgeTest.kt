package com.raihanx.myra

import com.raihanx.myra.automation.command.CommandParser
import com.raihanx.myra.automation.command.JarvisCommand
import com.raihanx.myra.devstudio.webforge.WebsiteAuditor
import com.raihanx.myra.devstudio.webforge.WebsiteVersionManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class WebsiteForgeTest {

    @Test
    fun auditsHtmlSeoBrokenLinksAndKeyExposureAccurately() {
        val tempDir = Files.createTempDirectory("myra_web_audit").toFile()
        try {
            File(tempDir, "index.html").writeText(
                """
                <!DOCTYPE html>
                <html>
                <head><title>Bad Site</title></head>
                <body>
                  <img src="missing-hero.png" />
                  <a href="broken.html">Broken</a>
                  <script src="js/app.js"></script>
                </body>
                </html>
                """.trimIndent()
            )
            File(tempDir, "js").mkdirs()
            File(tempDir, "js/app.js").writeText("const key = 'AIzaSyFakeSecret12345678901234567';")

            val issues = WebsiteAuditor.auditProject(tempDir)
            assertTrue(issues.any { it.message.contains("viewport", ignoreCase = true) })
            assertTrue(issues.any { it.message.contains("Broken local asset", ignoreCase = true) })
            assertTrue(issues.any { it.message.contains("alt description", ignoreCase = true) })
            assertTrue(issues.any { it.message.contains("API key", ignoreCase = true) })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun snapshotsAndRestoresWebsiteVersionsCleanly() {
        val tempDir = Files.createTempDirectory("myra_web_versions").toFile()
        try {
            val idx = File(tempDir, "index.html")
            idx.writeText("<h1>Version 1</h1>")
            val snap = WebsiteVersionManager.createSnapshot(tempDir, "Initial header")
            assertNotNull(snap)

            idx.writeText("<h1>Version 2 Edited</h1>")
            assertEquals("<h1>Version 2 Edited</h1>", idx.readText())

            val undone = WebsiteVersionManager.undoLastChange(tempDir)
            assertNotNull(undone)
            assertEquals("<h1>Version 1</h1>", idx.readText())
            assertFalse(WebsiteVersionManager.listSnapshots(tempDir).any { it.versionId == snap!!.versionId })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun parsesMultilingualWebsiteForgeVoiceCommands() {
        val genGaming = CommandParser.parse("MYRA, ek professional gaming website banao.").command
        assertTrue(genGaming is JarvisCommand.DevCreateWebsite)

        val genEcom = CommandParser.parse("Create an e-commerce website for my business.").command
        assertTrue(genEcom is JarvisCommand.DevCreateWebsite)

        val editProduct = CommandParser.parse("Add a product section.").command
        assertTrue(editProduct is JarvisCommand.DevEditProject)

        val editTheme = CommandParser.parse("Change the website theme.").command
        assertTrue(editTheme is JarvisCommand.DevEditProject)

        val editMobile = CommandParser.parse("Make the website mobile responsive.").command
        assertTrue(editMobile is JarvisCommand.DevEditProject)

        assertTrue(CommandParser.parse("Publish my website.").command is JarvisCommand.PublishWebsite)
        assertTrue(CommandParser.parse("Preview my website").command is JarvisCommand.PreviewWebsite)
        assertTrue(CommandParser.parse("Open MYRA Website Forge").command is JarvisCommand.OpenWebsiteForge)
    }
}
