package com.tanmaydatta.openwhispr.data

/**
 * Long-press alternate key map covering top-row digits, accented letters, and punctuation.
 */
object KeyAlternates {

    private val map: Map<String, List<String>> = mapOf(
        // Top row numbers (shown as corner hints on QWERTY)
        "q" to listOf("1"),
        "w" to listOf("2"),
        "e" to listOf("3", "é", "è", "ê", "ë", "ē"),
        "r" to listOf("4"),
        "t" to listOf("5"),
        "y" to listOf("6", "ý", "ÿ"),
        "u" to listOf("7", "ú", "ù", "û", "ü", "ū"),
        "i" to listOf("8", "í", "ì", "î", "ï", "ī"),
        "o" to listOf("9", "ó", "ò", "ô", "ö", "õ", "ø", "ō"),
        "p" to listOf("0"),
        // Accented letters
        "a" to listOf("á", "à", "â", "ä", "ã", "å", "ā", "æ"),
        "s" to listOf("ß", "ś", "š"),
        "d" to listOf("ď", "đ"),
        "l" to listOf("ł"),
        "z" to listOf("ž", "ź", "ż"),
        "c" to listOf("ç", "ć", "č"),
        "n" to listOf("ñ", "ń"),
        // Punctuation alternates
        "." to listOf("!", "?", ",", ";", ":", "…", "—", "\"", "'"),
        "," to listOf("'", "\"", "/", "-", "_", "@"),
        "?" to listOf("¿"),
        "!" to listOf("¡"),
        "-" to listOf("–", "—", "•"),
        "$" to listOf("€", "£", "¥", "¢", "₹"),
    )

    fun topRowHint(label: String): String? {
        return when (label.lowercase()) {
            "q" -> "1"
            "w" -> "2"
            "e" -> "3"
            "r" -> "4"
            "t" -> "5"
            "y" -> "6"
            "u" -> "7"
            "i" -> "8"
            "o" -> "9"
            "p" -> "0"
            else -> null
        }
    }

    fun forKey(label: String, uppercase: Boolean): List<String> {
        val lower = label.lowercase()
        val entries = map[lower] ?: return emptyList()
        if (!uppercase) return entries
        return entries.map { item ->
            if (item.length == 1 && item[0].isLetter()) item.uppercase() else item
        }
    }
}
