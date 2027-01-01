package com.tanmaydatta.openwhispr.engine

import java.util.Locale

/**
 * 100% offline deterministic transcript cleanup run before committing dictated text.
 * Handles:
 * - Filler word removal (um, uh, erm, ah, hmm)
 * - Spoken punctuation commands (comma, period, question mark, new line, etc.)
 * - Simple spoken self-corrections ("X no wait Y", "X I mean Y", "scratch that")
 * - Consecutive repeated stutter deduplication ("the the" -> "the")
 * - Spacing, punctuation, and sentence-start capitalization
 * - Custom personal dictionary canonical casing/spelling
 */
object TextPolisher {

    private val fillerWordRegex = Regex(
        pattern = """(?i)(?:^|(?<=[\s,]))(?:u+m+|u+h+|e+r+m*|a+h+|h+m+)(?:,|\b)(?=\s|$|[.,!?;:])""",
    )

    private val spokenPunctuationRules: List<Pair<Regex, String>> = listOf(
        Regex("""(?i)\bnew\s+paragraph\b""") to "\n\n",
        Regex("""(?i)\bnew\s+line\b""") to "\n",
        Regex("""(?i)\bexclamation\s+(?:mark|point)\b""") to "!",
        Regex("""(?i)\bquestion\s+mark\b""") to "?",
        Regex("""(?i)\bfull\s+stop\b""") to ".",
        Regex("""(?i)\bopen\s+quote\b""") to "\"",
        Regex("""(?i)\bclose\s+quote\b""") to "\"",
        Regex("""(?i)\bsemi\s*colon\b""") to ";",
        Regex("""(?i)\bcolon\b""") to ":",
        Regex("""(?i)\bcomma\b""") to ",",
        Regex("""(?i)\bperiod\b""") to ".",
        Regex("""(?i)\b(?:dash|hyphen)\b""") to "-",
    )

    private val correctionTriggerRegex = Regex(
        pattern = """(?i)[,;\s]*\b(no\s+wait|wait\s+no|i\s+mean|actually\s+no|scratch\s+that|or\s+rather)\b[,;\s]+""",
    )

    private val stutterRegex = Regex(
        pattern = """(?i)\b([a-zA-Z']+)(?:\s+\1\b)+""",
    )

    private val spaceBeforePunctRegex = Regex("""[ \t]+([.,!?;:])""")
    private val missingSpaceAfterPunctRegex = Regex("""([.,!?;:])([A-Za-z])""")
    private val multiSpaceRegex = Regex("""[ \t]{2,}""")
    private val spaceAroundNewlineRegex = Regex("""[ \t]*\n[ \t]*""")
    private val repeatedCommaRegex = Regex(""",\s*,+""")
    private val standaloneIRegex = Regex("""\bi\b""")
    private val sentenceCapRegex = Regex("""(^|[.!?\n]\s*)([a-z])""")

    fun polish(
        rawText: String,
        smartCleanupEnabled: Boolean = true,
        personalDictionary: List<String> = emptyList(),
    ): String {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return ""
        if (!smartCleanupEnabled) {
            return applyPersonalDictionary(trimmed, personalDictionary)
        }

        var text = trimmed

        // 1. Remove filler words ("um", "uh", "erm", "ah", "hmm")
        text = fillerWordRegex.replace(text, " ")

        // 2. Convert spoken punctuation commands
        for ((pattern, replacement) in spokenPunctuationRules) {
            text = pattern.replace(text, replacement)
        }

        // 3. Resolve spoken self-corrections ("meet at 5 no wait 6" -> "meet at 6")
        text = resolveSelfCorrections(text)

        // 4. Remove consecutive repeated stutters ("the the" -> "the")
        text = stutterRegex.replace(text) { match -> match.groupValues[1] }

        // 5. Normalize punctuation & newline spacing
        text = repeatedCommaRegex.replace(text, ",")
        text = spaceBeforePunctRegex.replace(text, "$1")
        text = missingSpaceAfterPunctRegex.replace(text, "$1 $2")
        text = spaceAroundNewlineRegex.replace(text, "\n")
        text = multiSpaceRegex.replace(text, " ").trim(' ', '\t', ',', ';')

        if (text.isEmpty()) return ""

        // 6. Capitalize standalone "I" and sentence-start characters (including after newlines)
        text = standaloneIRegex.replace(text, "I")
        text = sentenceCapRegex.replace(text) { match ->
            match.groupValues[1] + match.groupValues[2].uppercase(Locale.US)
        }

        // 7. Apply custom personal dictionary casing/spelling overrides
        text = applyPersonalDictionary(text, personalDictionary)

        return text
    }

    private fun applyPersonalDictionary(input: String, dictionary: List<String>): String {
        if (dictionary.isEmpty()) return input
        var result = input
        // Apply longest phrases first so multi-word names match before sub-words
        val sorted = dictionary.map { it.trim() }.filter { it.isNotEmpty() }.sortedByDescending { it.length }
        for (term in sorted) {
            val regex = Regex("""(?i)\b${Regex.escape(term)}\b""")
            result = regex.replace(result, Regex.escapeReplacement(term))
        }
        return result
    }

    private fun resolveSelfCorrections(input: String): String {
        var current = input
        repeat(6) {
            val match = correctionTriggerRegex.find(current) ?: return current
            val beforeRaw = current.substring(0, match.range.first).trimEnd(' ', ',', ';')
            val afterRaw = current.substring(match.range.last + 1).trimStart(' ', ',', ';')

            if (afterRaw.isEmpty()) {
                current = beforeRaw
                return@repeat
            }
            if (beforeRaw.isEmpty()) {
                current = afterRaw
                return@repeat
            }

            val afterClauseEnd = afterRaw.indexOfFirst { it == '.' || it == '!' || it == '?' || it == ',' || it == '\n' }
            val replacementPhrase = if (afterClauseEnd > 0) {
                afterRaw.substring(0, afterClauseEnd).trim()
            } else {
                afterRaw.trim()
            }
            val replacementWords = replacementPhrase.split(Regex("""\s+""")).filter { it.isNotEmpty() }

            val lastSentenceBreak = beforeRaw.lastIndexOfAny(charArrayOf('.', '!', '?', '\n'))
            val clauseStart = if (lastSentenceBreak >= 0) lastSentenceBreak + 1 else 0
            val prefixBeforeClause = beforeRaw.substring(0, clauseStart)
            val currentClause = beforeRaw.substring(clauseStart).trim()

            if (currentClause.isEmpty()) {
                current = if (prefixBeforeClause.isEmpty()) afterRaw else "$prefixBeforeClause $afterRaw"
                return@repeat
            }

            val clauseWords = currentClause.split(Regex("""\s+""")).filter { it.isNotEmpty() }
            val triggerText = match.groupValues[1].lowercase(Locale.US)

            val keptWords = if (triggerText.contains("scratch") || replacementWords.size >= clauseWords.size) {
                emptyList()
            } else {
                clauseWords.dropLast(replacementWords.size)
            }

            val rebuiltClause = if (keptWords.isEmpty()) {
                afterRaw
            } else {
                keptWords.joinToString(" ") + " " + afterRaw
            }

            current = if (prefixBeforeClause.isEmpty()) {
                rebuiltClause
            } else {
                prefixBeforeClause.trimEnd() + " " + rebuiltClause
            }
        }
        return current
    }
}
