package com.sanggi.ttlreader.data

import kotlinx.serialization.Serializable

@Serializable
data class NovelBook(
    val uriString: String,
    val title: String,
    val totalParagraphs: Int = 0,
    val lastParagraphIndex: Int = 0,
    val lastOpenedEpochMs: Long = 0L,
    val encodingName: String = "UTF-8"
) {
    fun progressPercent(): Int =
        if (totalParagraphs <= 1) 0
        else ((lastParagraphIndex.toFloat() / (totalParagraphs - 1)) * 100f).toInt().coerceIn(0, 100)
}

@Serializable
data class PronunciationRule(
    val id: String,
    val target: String,
    val replacement: String
)

enum class TtsPresetType(
    val title: String,
    val subtitle: String,
    val speed: Float,
    val pitch: Float,
    val pauseMs: Long
) {
    CALM_FAST(
        title = "차분한 낭독 (추천)",
        subtitle = "1.45배속 · 차분한 톤 · 고배속 몰입형",
        speed = 1.45f,
        pitch = 0.92f,
        pauseMs = 300L
    ),
    SPEED_RUN(
        title = "빠른 진도",
        subtitle = "1.75배속 · 또렷한 톤 · 짧은 문단 쉼",
        speed = 1.75f,
        pitch = 0.95f,
        pauseMs = 180L
    ),
    COMFORT(
        title = "편안한 기본",
        subtitle = "1.25배속 · 자연스러운 톤 · 여유로운 호흡",
        speed = 1.25f,
        pitch = 1.00f,
        pauseMs = 420L
    )
}

@Serializable
data class ReaderSettings(
    val speed: Float = 1.45f,
    val pitch: Float = 0.92f,
    val paragraphPauseMs: Long = 300L,
    val enginePackage: String = "",
    val voiceName: String = "",
    val selectedPreset: TtsPresetType? = TtsPresetType.CALM_FAST,
    val skipSymbols: Boolean = true,
    val oledDarkMode: Boolean = true,
    val fontSizeSp: Int = 18,
    val keepScreenOnWhilePlaying: Boolean = false
)

data class ChapterItem(
    val title: String,
    val paragraphIndex: Int
)

data class SearchHit(
    val paragraphIndex: Int,
    val snippet: String,
    val percent: Int
)

data class TtsEngineOption(
    val packageName: String,
    val label: String
)

data class TtsVoiceOption(
    val name: String,
    val displayLabel: String,
    val quality: Int
)
