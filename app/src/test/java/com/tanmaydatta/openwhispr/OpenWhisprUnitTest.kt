package com.tanmaydatta.openwhispr

import com.tanmaydatta.openwhispr.data.EmojiData
import com.tanmaydatta.openwhispr.data.KeyAlternates
import com.tanmaydatta.openwhispr.engine.DictationMode
import com.tanmaydatta.openwhispr.engine.KeyboardTheme
import com.tanmaydatta.openwhispr.engine.ModelStorageManager
import com.tanmaydatta.openwhispr.engine.OpenWhisprLanguage
import com.tanmaydatta.openwhispr.engine.TextPolisher
import com.tanmaydatta.openwhispr.engine.WaveStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenWhisprUnitTest {

    @Test
    fun textPolisher_removesFillersAndStutters() {
        val cleaned = TextPolisher.polish("um hello ,  uh the the world .  erm i am ready")
        assertEquals("Hello, the world. I am ready", cleaned)
    }

    @Test
    fun textPolisher_resolvesSimpleSelfCorrections() {
        assertEquals("Meet at six", TextPolisher.polish("meet at five no wait six"))
        assertEquals("Send it to jane.", TextPolisher.polish("send it to john, i mean jane."))
    }

    @Test
    fun textPolisher_convertsSpokenPunctuation() {
        val out = TextPolisher.polish("hello comma how are you question mark new line great exclamation mark")
        assertEquals("Hello, how are you?\nGreat!", out)
    }

    @Test
    fun textPolisher_appliesPersonalDictionaryCasing() {
        val out = TextPolisher.polish(
            rawText = "please send openflow and tinyasr notes to tanmay",
            smartCleanupEnabled = true,
            personalDictionary = listOf("OpenFlow", "TinyASR", "Tanmay"),
        )
        assertEquals("Please send OpenFlow and TinyASR notes to Tanmay", out)
    }

    @Test
    fun textPolisher_respectsDisabledToggle() {
        val raw = "um the the raw text"
        assertEquals(raw, TextPolisher.polish(raw, smartCleanupEnabled = false))
    }

    @Test
    fun keyAlternates_returnsTopRowDigitsAndAccents() {
        assertEquals("1", KeyAlternates.topRowHint("q"))
        assertEquals("0", KeyAlternates.topRowHint("p"))
        assertTrue(KeyAlternates.forKey("e", uppercase = false).contains("é"))
        assertTrue(KeyAlternates.forKey("e", uppercase = true).contains("É"))
        assertTrue(KeyAlternates.forKey(".", uppercase = false).contains("?"))
    }

    @Test
    fun emojiData_andEnumsAreValid() {
        assertEquals(6, EmojiData.categories.size)
        assertTrue(EmojiData.categories.all { it.emojis.isNotEmpty() })
        assertEquals(4, WaveStyle.entries.size)
        assertEquals(WaveStyle.RIBBON, WaveStyle.fromPrefValue("ribbon"))
        assertEquals(KeyboardTheme.CREAM, KeyboardTheme.fromPrefValue("cream"))
        assertEquals(DictationMode.HOLD_TO_SPEAK, DictationMode.TAP_TO_SPEAK.toggled())
        assertEquals(OpenWhisprLanguage.GERMAN, OpenWhisprLanguage.fromCode("DE"))
        assertEquals("16.9 MB", ModelStorageManager.formatMegabytes((16.9 * 1024 * 1024).toLong()))
    }
}
