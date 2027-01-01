package com.tanmaydatta.openwhispr.data

import android.content.Context
import android.content.SharedPreferences

data class ClipboardEntry(
    val id: Long,
    val text: String,
    val timestampMs: Long,
    val pinned: Boolean = false,
)

/**
 * Privacy-first local clipboard history store (no INTERNET permission, capped at 12 entries).
 */
class ClipboardStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadEntries(): List<ClipboardEntry> {
        val raw = prefs.getString(KEY_ITEMS, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(ITEM_SEP).mapNotNull { chunk ->
            val parts = chunk.split(FIELD_SEP, limit = 4)
            if (parts.size < 4) return@mapNotNull null
            val id = parts[0].toLongOrNull() ?: return@mapNotNull null
            val ts = parts[1].toLongOrNull() ?: 0L
            val pinned = parts[2] == "1"
            val text = parts[3]
            if (text.isEmpty()) null else ClipboardEntry(id, text, ts, pinned)
        }.sortedWith(compareByDescending<ClipboardEntry> { it.pinned }.thenByDescending { it.timestampMs })
    }

    fun recordClip(rawText: String?): List<ClipboardEntry> {
        val text = rawText?.trim().orEmpty()
        if (text.isEmpty()) return loadEntries()
        val existing = loadEntries()
        val existingMatch = existing.firstOrNull { it.text == text }
        val now = System.currentTimeMillis()

        val updated = if (existingMatch != null) {
            existing.map {
                if (it.id == existingMatch.id) it.copy(timestampMs = now) else it
            }
        } else {
            val newEntry = ClipboardEntry(
                id = now,
                text = text.take(MAX_CLIP_LENGTH),
                timestampMs = now,
                pinned = false,
            )
            listOf(newEntry) + existing
        }

        val sorted = updated.sortedWith(
            compareByDescending<ClipboardEntry> { it.pinned }.thenByDescending { it.timestampMs },
        )
        val trimmed = trimToLimit(sorted)
        saveEntries(trimmed)
        return trimmed
    }

    fun togglePin(id: Long): List<ClipboardEntry> {
        val updated = loadEntries().map {
            if (it.id == id) it.copy(pinned = !it.pinned) else it
        }.sortedWith(compareByDescending<ClipboardEntry> { it.pinned }.thenByDescending { it.timestampMs })
        saveEntries(updated)
        return updated
    }

    fun deleteEntry(id: Long): List<ClipboardEntry> {
        val updated = loadEntries().filterNot { it.id == id }
        saveEntries(updated)
        return updated
    }

    fun clearUnpinned(): List<ClipboardEntry> {
        val remaining = loadEntries().filter { it.pinned }
        saveEntries(remaining)
        return remaining
    }

    fun clearAll(): List<ClipboardEntry> {
        prefs.edit().remove(KEY_ITEMS).apply()
        return emptyList()
    }

    private fun trimToLimit(entries: List<ClipboardEntry>): List<ClipboardEntry> {
        val pinned = entries.filter { it.pinned }
        val unpinnedBudget = (MAX_ENTRIES - pinned.size).coerceAtLeast(0)
        val unpinned = entries.filterNot { it.pinned }.take(unpinnedBudget)
        return (pinned + unpinned).sortedWith(
            compareByDescending<ClipboardEntry> { it.pinned }.thenByDescending { it.timestampMs },
        )
    }

    private fun saveEntries(entries: List<ClipboardEntry>) {
        val serialized = entries.joinToString(ITEM_SEP) { entry ->
            val sanitized = entry.text
                .replace(ITEM_SEP, " ")
                .replace(FIELD_SEP, " ")
            "${entry.id}$FIELD_SEP${entry.timestampMs}$FIELD_SEP${if (entry.pinned) "1" else "0"}$FIELD_SEP$sanitized"
        }
        prefs.edit().putString(KEY_ITEMS, serialized).apply()
    }

    companion object {
        private const val PREFS_NAME = "openflow_clipboard"
        private const val KEY_ITEMS = "entries"
        private const val ITEM_SEP = "\u001E"
        private const val FIELD_SEP = "\u001F"
        private const val MAX_ENTRIES = 12
        private const val MAX_CLIP_LENGTH = 600
    }
}
