package com.raihanx.myra

import com.raihanx.myra.automation.command.CommandParser
import com.raihanx.myra.automation.command.JarvisCommand
import com.raihanx.myra.connectors.ConnectorCategory
import com.raihanx.myra.connectors.ConnectorRegistry
import com.raihanx.myra.intelligence.creator.CreatorRecognitionManager
import com.raihanx.myra.intelligence.shopping.ShoppingIntelligenceEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MyraExtendedCapabilitiesTest {

    @Test
    fun parsesShoppingIntelligenceQueriesAndValidatesPlatformUrls() {
        val q1 = CommandParser.parse("Find best wireless headphones under 2000 on Flipkart and Myntra").command
        assertTrue(q1 is JarvisCommand.ShoppingResearch)

        val q2 = CommandParser.parse("Compare kurti price on Meesho and Myntra").command
        assertTrue(q2 is JarvisCommand.ShoppingResearch)

        assertTrue(ShoppingIntelligenceEngine.isSupportedShoppingUrl("https://www.myntra.com/shoes/demo"))
        assertTrue(ShoppingIntelligenceEngine.isSupportedShoppingUrl("https://www.flipkart.com/item/p/123"))
        assertTrue(ShoppingIntelligenceEngine.isSupportedShoppingUrl("https://www.meesho.com/s/p/456"))
        assertFalse(ShoppingIntelligenceEngine.isSupportedShoppingUrl("https://untrusted-site.example/product"))

        val parsed = ShoppingIntelligenceEngine.parseGroundedShoppingJson(
            rawText = """{"spokenSummary":"Flipkart offers lower price.","comparisonSummary":"Specs compared.","products":[{"title":"Noise Buds","platform":"Flipkart","price":"₹1,199","rating":"4.3★","productUrl":"https://www.flipkart.com/noise-buds"}]}""",
            groundedUrls = setOf("https://www.flipkart.com/noise-buds"),
            query = "Noise Buds"
        )
        assertTrue(parsed.success)
        assertEquals(1, parsed.products.size)
        assertEquals("Flipkart", parsed.products.first().platform)
    }

    @Test
    fun recognizesCreatorAndTutorialRequestsNaturally() {
        assertTrue(CreatorRecognitionManager.isCreatorOrBuildTutorialQuestion("How can I build an AI assistant like you?"))
        assertTrue(CreatorRecognitionManager.isCreatorOrBuildTutorialQuestion("How can I make an app like MYRA?"))
        assertTrue(CreatorRecognitionManager.isCreatorOrBuildTutorialQuestion("Where can I find your development tutorials?"))

        val cmd = CommandParser.parse("How can I build an AI assistant like you?").command
        assertTrue(cmd is JarvisCommand.CreatorTutorialPrompt)

        val hindiReply = CreatorRecognitionManager.handleCreatorOrTutorialQuestion("Tere jaisa AI kaise banaye?", "Hinglish")
        assertTrue(hindiReply.contains("Raihan Official7"))
    }

    @Test
    fun parsesSmartConnectivityHindiHinglishVoiceCommands() {
        assertTrue((CommandParser.parse("MYRA, Bluetooth on karo.").command as? JarvisCommand.ConnectivityBluetoothToggle)?.enable == true)
        assertTrue((CommandParser.parse("MYRA, Bluetooth off karo.").command as? JarvisCommand.ConnectivityBluetoothToggle)?.enable == false)
        assertTrue(CommandParser.parse("MYRA, mere headphone connect karo.").command is JarvisCommand.ConnectivityBluetoothConnect)
        assertTrue(CommandParser.parse("MYRA, connected Bluetooth device ka naam batao.").command is JarvisCommand.ConnectivityBluetoothStatus)
        assertTrue(CommandParser.parse("MYRA, headphone disconnect karo.").command is JarvisCommand.ConnectivityBluetoothDisconnect)
        assertTrue(CommandParser.parse("MYRA, Bluetooth devices scan karo.").command is JarvisCommand.ConnectivityBluetoothScan)

        assertTrue((CommandParser.parse("MYRA, Wi-Fi on karo.").command as? JarvisCommand.ConnectivityWifiToggle)?.enable == true)
        assertTrue((CommandParser.parse("MYRA, Wi-Fi off karo.").command as? JarvisCommand.ConnectivityWifiToggle)?.enable == false)
        assertTrue(CommandParser.parse("MYRA, available Wi-Fi dikhao.").command is JarvisCommand.ConnectivityWifiScan)
        assertTrue(CommandParser.parse("MYRA, ghar ke Wi-Fi se connect karo.").command is JarvisCommand.ConnectivityWifiConnect)
        assertTrue(CommandParser.parse("MYRA, connected Wi-Fi ka naam batao.").command is JarvisCommand.ConnectivityWifiStatus)
        assertTrue(CommandParser.parse("MYRA, Wi-Fi settings kholo.").command is JarvisCommand.ConnectivityWifiSettings)
    }

    @Test
    fun verifiesAllTwelveConnectorsAndTrendingMusicVoiceCommands() {
        val all = ConnectorRegistry.ALL_CONNECTORS
        assertEquals(12, all.size)
        val categories = all.map { it.category }.toSet()
        assertTrue(categories.contains(ConnectorCategory.COMMUNICATION))
        assertTrue(categories.contains(ConnectorCategory.PRODUCTIVITY))
        assertTrue(categories.contains(ConnectorCategory.AI_SERVICES))
        assertTrue(categories.contains(ConnectorCategory.CLOUD_SERVICES))
        assertTrue(categories.contains(ConnectorCategory.DEVELOPER_TOOLS))
        assertTrue(categories.contains(ConnectorCategory.ENTERTAINMENT))

        assertTrue(CommandParser.parse("MYRA, Instagram ke trending songs batao.").command is JarvisCommand.DiscoverInstagramMusic)
        assertTrue(CommandParser.parse("MYRA, aaj ka viral Reels song sunao.").command is JarvisCommand.DiscoverInstagramMusic)
        val hindiMusic = CommandParser.parse("MYRA, trending Hindi songs dikhao.").command as? JarvisCommand.DiscoverInstagramMusic
        assertEquals("HINDI", hindiMusic?.category)
        val saiyaara = CommandParser.parse("MYRA, Saiyaara search karo.").command as? JarvisCommand.DiscoverInstagramMusic
        assertEquals("saiyaara", saiyaara?.searchQuery)
    }
}
