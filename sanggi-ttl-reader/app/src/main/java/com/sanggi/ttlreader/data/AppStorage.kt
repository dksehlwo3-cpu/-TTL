package com.sanggi.ttlreader.data

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class AppStorage(context: Context) {

    private val prefs = context.getSharedPreferences("sanggi_ttl_reader_v1", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun getBooks(): List<NovelBook> {
        val raw = prefs.getString(KEY_BOOKS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<NovelBook>>(raw) }
            .getOrDefault(emptyList())
            .sortedByDescending { it.lastOpenedEpochMs }
    }

    fun saveBook(book: NovelBook) {
        val list = getBooks().toMutableList()
        list.removeAll { it.uriString == book.uriString }
        list.add(0, book)
        prefs.edit().putString(KEY_BOOKS, json.encodeToString(list.take(50))).apply()
    }

    fun updateBookProgress(uriString: String, index: Int, total: Int) {
        val list = getBooks().toMutableList()
        val pos = list.indexOfFirst { it.uriString == uriString }
        if (pos >= 0) {
            list[pos] = list[pos].copy(
                lastParagraphIndex = index.coerceIn(0, (total - 1).coerceAtLeast(0)),
                totalParagraphs = total,
                lastOpenedEpochMs = System.currentTimeMillis()
            )
            prefs.edit().putString(KEY_BOOKS, json.encodeToString(list)).apply()
        }
    }

    fun deleteBook(uriString: String) {
        val list = getBooks().filterNot { it.uriString == uriString }
        prefs.edit().putString(KEY_BOOKS, json.encodeToString(list)).apply()
    }

    fun getSettings(): ReaderSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return ReaderSettings()
        return runCatching { json.decodeFromString<ReaderSettings>(raw) }.getOrDefault(ReaderSettings())
    }

    fun saveSettings(settings: ReaderSettings) {
        prefs.edit().putString(KEY_SETTINGS, json.encodeToString(settings)).apply()
    }

    fun getPronunciationRules(): List<PronunciationRule> {
        val raw = prefs.getString(KEY_RULES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<PronunciationRule>>(raw) }.getOrDefault(emptyList())
    }

    fun savePronunciationRules(rules: List<PronunciationRule>) {
        prefs.edit().putString(KEY_RULES, json.encodeToString(rules)).apply()
    }

    companion object {
        private const val KEY_BOOKS = "books_v1"
        private const val KEY_SETTINGS = "settings_v1"
        private const val KEY_RULES = "pronunciation_rules_v1"
    }
}
