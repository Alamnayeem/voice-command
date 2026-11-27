package com.offlinevoicecommander

import com.offlinevoicecommander.utils.TextNormalizer
import com.offlinevoicecommander.voice.ListeningMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextNormalizerTest {

    @Test
    fun defaultListeningModeIsBoth() {
        assertEquals(ListeningMode.BOTH, ListeningMode.fromKey(null))
    }

    @Test
    fun expandsBanglaAppAliases() {
        val expanded = TextNormalizer.expandBanglaAppAlias("ফেসবুক খোলো")
        assertTrue(expanded.contains("facebook"))
        val phonetic = TextNormalizer.expandBanglaAppAlias("ফেইসবুক")
        assertTrue(phonetic.contains("facebook"))
    }

    @Test
    fun mapsBanglaUiLabels() {
        assertEquals("Like", TextNormalizer.mapBanglaUiLabel("লাইক"))
        assertEquals("Subscribe", TextNormalizer.mapBanglaUiLabel("সাবস্ক্রাইব"))
    }

    @Test
    fun detectsBanglaCharacters() {
        assertTrue(TextNormalizer.containsBanglaCharacters("টর্চ চালু করো"))
    }
}
