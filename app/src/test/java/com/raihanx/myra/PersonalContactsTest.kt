package com.raihanx.myra

import com.raihanx.myra.automation.command.CommandParser
import com.raihanx.myra.automation.command.JarvisCommand
import com.raihanx.myra.data.contacts.PersonalContactEntity
import com.raihanx.myra.data.contacts.PersonalContactRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalContactsTest {

    private val sampleList = listOf(
        PersonalContactEntity(
            id = "1",
            name = "Baba",
            phoneNumber = "+8801711111111",
            normalizedPhone = "1711111111",
            aliases = "Papa, Father, Abbu",
            notes = "Family"
        ),
        PersonalContactEntity(
            id = "2",
            name = "Kaku",
            phoneNumber = "+8801822222222",
            normalizedPhone = "1822222222",
            aliases = "Chacha",
            notes = ""
        ),
        PersonalContactEntity(
            id = "3",
            name = "Rakib",
            phoneNumber = "01933333333",
            normalizedPhone = "1933333333",
            aliases = "Friend",
            notes = "College"
        ),
        PersonalContactEntity(
            id = "4",
            name = "Mama Home",
            phoneNumber = "+8801644444444",
            normalizedPhone = "1644444444",
            aliases = "Mama",
            notes = ""
        ),
        PersonalContactEntity(
            id = "5",
            name = "Mama Office",
            phoneNumber = "+8801555555555",
            normalizedPhone = "1555555555",
            aliases = "Mama",
            notes = ""
        )
    )

    @Test
    fun resolvesExactAliasesIndicAndFuzzyMatches() {
        // Exact + alias resolution for Baba
        listOf("Baba", "Papa", "Father", "Abbu", "বাবা", "पापा").forEach { q ->
            val res = PersonalContactRepository.matchContacts(q, sampleList)
            assertTrue("Expected single match for $q", res is PersonalContactRepository.LookupResult.Single)
            assertEquals("Baba", (res as PersonalContactRepository.LookupResult.Single).contact.name)
        }

        // Script transliteration for Rakib / Kaku
        val bnRakib = PersonalContactRepository.matchContacts("রাকিব", sampleList)
        assertTrue(bnRakib is PersonalContactRepository.LookupResult.Single)
        assertEquals("Rakib", (bnRakib as PersonalContactRepository.LookupResult.Single).contact.name)

        val fuzzyRakib = PersonalContactRepository.matchContacts("Rakibb", sampleList)
        assertTrue(fuzzyRakib is PersonalContactRepository.LookupResult.Single)
        assertEquals("Rakib", (fuzzyRakib as PersonalContactRepository.LookupResult.Single).contact.name)
    }

    @Test
    fun surfacesMultipleMatchesWithoutGuessingRandomly() {
        val res = PersonalContactRepository.matchContacts("Mama", sampleList)
        assertTrue(res is PersonalContactRepository.LookupResult.Multiple)
        assertEquals(2, (res as PersonalContactRepository.LookupResult.Multiple).candidates.size)
    }

    @Test
    fun validatesPhonesAndFormatsWhatsAppNumbersCleanly() {
        assertNotNull(PersonalContactRepository.validateAndNormalizePhone("+8801712345678"))
        assertNotNull(PersonalContactRepository.validateAndNormalizePhone("01712-345678"))
        assertNull(PersonalContactRepository.validateAndNormalizePhone("abc"))
        assertNull(PersonalContactRepository.validateAndNormalizePhone("123"))

        assertEquals("8801712345678", PersonalContactRepository.formatForWhatsApp("01712345678"))
        assertEquals("8801712345678", PersonalContactRepository.formatForWhatsApp("+8801712345678"))
        assertEquals("919876543210", PersonalContactRepository.formatForWhatsApp("9876543210"))
    }

    @Test
    fun parsesMultilingualPersonalContactVoiceCommands() {
        val c1 = CommandParser.parse("MYRA, call Baba.").command
        assertTrue(c1 is JarvisCommand.PhoneCall)
        assertEquals("baba", (c1 as JarvisCommand.PhoneCall).contactOrNumber)

        val c2 = CommandParser.parse("Papa ko phone karo").command
        assertTrue(c2 is JarvisCommand.PhoneCall)
        assertEquals("papa", (c2 as JarvisCommand.PhoneCall).contactOrNumber)

        val c3 = CommandParser.parse("Kaku ko call karo").command
        assertTrue(c3 is JarvisCommand.PhoneCall)
        assertEquals("kaku", (c3 as JarvisCommand.PhoneCall).contactOrNumber)

        val c4 = CommandParser.parse("WhatsApp message Rakib").command
        assertTrue(c4 is JarvisCommand.WhatsAppOpenChat)
        assertEquals("rakib", (c4 as JarvisCommand.WhatsAppOpenChat).contact)

        val c5 = CommandParser.parse("Send a WhatsApp message to Mama").command
        assertTrue(c5 is JarvisCommand.WhatsAppOpenChat)

        val c6 = CommandParser.parse("WhatsApp call Baba").command
        assertTrue(c6 is JarvisCommand.WhatsAppCall)

        val c7 = CommandParser.parse("Find Kaku's number").command
        assertTrue(c7 is JarvisCommand.FindContactNumber)

        val c8 = CommandParser.parse("Show my saved contacts").command
        assertTrue(c8 is JarvisCommand.ShowPersonalContacts)
    }
}
