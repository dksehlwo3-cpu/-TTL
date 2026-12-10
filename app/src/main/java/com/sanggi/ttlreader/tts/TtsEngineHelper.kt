package com.sanggi.ttlreader.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import com.sanggi.ttlreader.data.TtsEngineOption
import com.sanggi.ttlreader.data.TtsPresetType
import com.sanggi.ttlreader.data.TtsVoiceOption
import java.util.Locale

object TtsEngineHelper {

    private var previewTts: TextToSpeech? = null

    fun listEngines(tts: TextToSpeech?): List<TtsEngineOption> {
        if (tts == null) return emptyList()
        return tts.engines.map { info ->
            val friendly = when {
                info.name.contains("samsung", ignoreCase = true) -> "삼성 TTS (${info.label})"
                info.name.contains("google", ignoreCase = true) -> "Google TTS (${info.label})"
                else -> info.label
            }
            TtsEngineOption(packageName = info.name, label = friendly)
        }
    }

    fun listKoreanVoices(tts: TextToSpeech?): List<TtsVoiceOption> {
        if (tts == null) return emptyList()
        val voices = runCatching { tts.voices }.getOrNull().orEmpty()
        return voices
            .filter { it.locale.language == "ko" }
            .sortedWith(
                compareByDescending<Voice> { !it.isNetworkConnectionRequired }
                    .thenByDescending { it.quality }
                    .thenBy { it.name }
            )
            .mapIndexed { idx, v ->
                val netTag = if (v.isNetworkConnectionRequired) "온라인" else "오프라인"
                val qualTag = if (v.quality >= Voice.QUALITY_HIGH) "고음질" else "일반"
                val shortCode = v.name.substringAfterLast("-").take(14)
                TtsVoiceOption(
                    name = v.name,
                    displayLabel = "한국어 음성 ${idx + 1} ($qualTag·$netTag·$shortCode)",
                    quality = v.quality
                )
            }
    }

    fun pickBestOfflineKoreanVoice(tts: TextToSpeech?): Voice? {
        if (tts == null) return null
        val koVoices = runCatching { tts.voices }.getOrNull()
            ?.filter { it.locale.language == "ko" }
            .orEmpty()
        if (koVoices.isEmpty()) return null

        // Prefer offline high-quality female-leaning voices (e.g., Google kof/kor-x-ism/ism, Samsung female)
        return koVoices
            .sortedWith(
                compareByDescending<Voice> { !it.isNetworkConnectionRequired }
                    .thenByDescending { it.quality }
                    .thenByDescending { v ->
                        val n = v.name.lowercase()
                        n.contains("f00") || n.contains("female") || n.contains("woman") ||
                            n.contains("ism") || n.contains("yuna") || n.contains("siri") || n.contains("ko-kr-x")
                    }
            )
            .firstOrNull()
    }

    fun previewPreset(
        context: Context,
        preset: TtsPresetType,
        enginePackage: String,
        voiceName: String
    ) {
        stopPreview()
        val appCtx = context.applicationContext
        val sampleText = "차가운 밤바람이 스쳐 지나갔다. 그는 검을 고쳐 쥐고 어둠 속으로 한 걸음 내디뎠다."

        lateinit var ttsInstance: TextToSpeech
        val listener = TextToSpeech.OnInitListener { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsInstance.language = Locale.KOREAN
                if (voiceName.isNotBlank()) {
                    runCatching { ttsInstance.voices?.find { it.name == voiceName } }
                        .getOrNull()?.let { ttsInstance.voice = it }
                } else {
                    pickBestOfflineKoreanVoice(ttsInstance)?.let { ttsInstance.voice = it }
                }
                ttsInstance.setSpeechRate(preset.speed)
                ttsInstance.setPitch(preset.pitch)
                ttsInstance.speak(sampleText, TextToSpeech.QUEUE_FLUSH, Bundle(), "preview_${preset.name}")
            }
        }
        ttsInstance = if (enginePackage.isNotBlank()) {
            TextToSpeech(appCtx, listener, enginePackage)
        } else {
            TextToSpeech(appCtx, listener)
        }
        previewTts = ttsInstance
    }

    fun stopPreview() {
        runCatching {
            previewTts?.stop()
            previewTts?.shutdown()
        }
        previewTts = null
    }
}
