package com.raihanx.myra

import com.raihanx.myra.data.memory.timetravel.MemoryPrivacyFilter
import com.raihanx.myra.data.memory.timetravel.TimeTravelEmbeddings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimeTravelMemoryTest {

    @Test
    fun blocksSensitiveCredentialsAndFillers() {
        assertTrue(MemoryPrivacyFilter.containsSensitiveCredential("my password is supersecret123"))
        assertTrue(MemoryPrivacyFilter.containsSensitiveCredential("OTP is 482910"))
        assertTrue(MemoryPrivacyFilter.containsSensitiveCredential("AIzaSyD1234567890ABCDEFGHIJKLMN"))
        assertFalse(MemoryPrivacyFilter.containsSensitiveCredential("We decided to use Room database for MYRA"))
        assertTrue(MemoryPrivacyFilter.isInsignificantFiller("ok"))
        assertFalse(MemoryPrivacyFilter.isInsignificantFiller("Continue yesterday's APK update system project"))
    }

    @Test
    fun computesMeaningfulSemanticSimilarity() {
        val a = TimeTravelEmbeddings.embed("automatic apk update system github release")
        val b = TimeTravelEmbeddings.embed("apk update system on github releases")
        val unrelated = TimeTravelEmbeddings.embed("play arijit singh romantic song on youtube")

        assertTrue(TimeTravelEmbeddings.cosine(a, b) > TimeTravelEmbeddings.cosine(a, unrelated))
        assertTrue(TimeTravelEmbeddings.cosine(a, b) > 0.55f)
    }
}
