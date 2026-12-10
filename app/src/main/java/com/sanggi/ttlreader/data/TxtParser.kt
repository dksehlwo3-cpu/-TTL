package com.sanggi.ttlreader.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

data class ParsedNovel(
    val title: String,
    val encodingName: String,
    val paragraphs: List<String>,
    val chapters: List<ChapterItem>
)

object TxtParser {

    private val dividerRegex = Regex("^[=\\-*~#_·•◆◇■□★☆●○\\s]{3,}$")
    private val urlRegex = Regex("https?://\\S+")
    private val chapterRegex = Regex(
        "^(?:제?\\s*\\d+\\s*[화장회부권편]|[\\[(]?\\d{1,4}\\s*[화장회][\\])]?|프롤로그|에필로그|외전|작가의\\s*말|Prologue|Epilogue|Chapter\\s+\\d+).*$",
        RegexOption.IGNORE_CASE
    )

    fun readFileName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val name = c.getString(idx)
                    if (!name.isNullOrBlank()) return name.removeSuffix(".txt").removeSuffix(".TXT")
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.removeSuffix(".txt") ?: "소설"
    }

    fun parseUri(context: Context, uri: Uri, skipSymbols: Boolean): ParsedNovel {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("파일을 열 수 없습니다.")
        val (text, encName) = decodeSmart(bytes)
        val rawLines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')

        val paragraphs = ArrayList<String>(rawLines.size / 2 + 16)
        val chapters = ArrayList<ChapterItem>()

        for (raw in rawLines) {
            var line = raw.trim()
            if (line.isEmpty()) continue
            if (skipSymbols) {
                if (dividerRegex.matches(line)) continue
                line = line.replace(urlRegex, "").trim()
                if (line.isEmpty()) continue
            }
            val idx = paragraphs.size
            paragraphs.add(line)
            if (line.length <= 50 && chapterRegex.matches(line)) {
                chapters.add(ChapterItem(title = line, paragraphIndex = idx))
            }
        }

        if (paragraphs.isEmpty()) {
            paragraphs.add("내용이 비어 있는 파일입니다.")
        }

        return ParsedNovel(
            title = readFileName(context, uri),
            encodingName = encName,
            paragraphs = paragraphs,
            chapters = chapters
        )
    }

    fun applyRulesForSpeech(
        text: String,
        rules: List<PronunciationRule>,
        skipSymbols: Boolean
    ): String {
        var result = text
        if (skipSymbols) {
            result = result
                .replace(Regex("[=\\-*~#_]{2,}"), " ")
                .replace("「", "\"")
                .replace("」", "\"")
                .replace("『", "\"")
                .replace("』", "\"")
        }
        for (r in rules) {
            if (r.target.isNotBlank()) {
                result = result.replace(r.target, r.replacement)
            }
        }
        return result.trim()
    }

    fun search(paragraphs: List<String>, query: String, maxResults: Int = 150): List<SearchHit> {
        val q = query.trim()
        if (q.isBlank() || paragraphs.isEmpty()) return emptyList()
        val hits = ArrayList<SearchHit>()
        val total = (paragraphs.size - 1).coerceAtLeast(1)
        for (i in paragraphs.indices) {
            val p = paragraphs[i]
            if (p.contains(q, ignoreCase = true)) {
                val pct = ((i.toFloat() / total) * 100f).toInt().coerceIn(0, 100)
                val snippet = if (p.length <= 90) p else {
                    val pos = p.indexOf(q, ignoreCase = true).coerceAtLeast(0)
                    val start = (pos - 25).coerceAtLeast(0)
                    val end = (pos + q.length + 45).coerceAtMost(p.length)
                    (if (start > 0) "…" else "") + p.substring(start, end) + (if (end < p.length) "…" else "")
                }
                hits.add(SearchHit(paragraphIndex = i, snippet = snippet, percent = pct))
                if (hits.size >= maxResults) break
            }
        }
        return hits
    }

    private fun decodeSmart(bytes: ByteArray): Pair<String, String> {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8) to "UTF-8"
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE) to "UTF-16LE"
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE) to "UTF-16BE"
        }

        // Strict UTF-8 check
        runCatching {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            return decoder.decode(ByteBuffer.wrap(bytes)).toString() to "UTF-8"
        }

        // Fallback to Korean CP949 / EUC-KR
        val cp949 = runCatching { Charset.forName("x-windows-949") }.getOrNull()
            ?: runCatching { Charset.forName("EUC-KR") }.getOrNull()
            ?: Charsets.UTF_8
        return String(bytes, cp949) to cp949.name()
    }
}
