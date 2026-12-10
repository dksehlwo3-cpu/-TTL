package com.sanggi.ttlreader.tts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import com.sanggi.ttlreader.MainActivity
import com.sanggi.ttlreader.R
import com.sanggi.ttlreader.data.AppStorage
import com.sanggi.ttlreader.data.ChapterItem
import com.sanggi.ttlreader.data.NovelBook
import com.sanggi.ttlreader.data.PronunciationRule
import com.sanggi.ttlreader.data.ReaderSettings
import com.sanggi.ttlreader.data.TtsEngineOption
import com.sanggi.ttlreader.data.TtsVoiceOption
import com.sanggi.ttlreader.data.TxtParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

data class PlaybackUiState(
    val book: NovelBook? = null,
    val paragraphs: List<String> = emptyList(),
    val chapters: List<ChapterItem> = emptyList(),
    val currentIndex: Int = 0,
    val isPlaying: Boolean = false,
    val sleepTimerRemainingSec: Int = 0,
    val engines: List<TtsEngineOption> = emptyList(),
    val voices: List<TtsVoiceOption> = emptyList(),
    val statusNote: String? = null
)

object PlaybackController {
    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    internal var activeService: TtsPlaybackService? = null

    fun setLoadedBook(book: NovelBook, paragraphs: List<String>, chapters: List<ChapterItem>) {
        val safeIdx = book.lastParagraphIndex.coerceIn(0, (paragraphs.size - 1).coerceAtLeast(0))
        _state.update {
            it.copy(
                book = book.copy(lastParagraphIndex = safeIdx, totalParagraphs = paragraphs.size),
                paragraphs = paragraphs,
                chapters = chapters,
                currentIndex = safeIdx,
                isPlaying = false,
                statusNote = null
            )
        }
        activeService?.pauseInternal(keepForeground = false)
    }

    fun updateAvailableEnginesAndVoices(engines: List<TtsEngineOption>, voices: List<TtsVoiceOption>) {
        _state.update { it.copy(engines = engines, voices = voices) }
    }

    internal fun updateIndex(index: Int, playing: Boolean) {
        _state.update { it.copy(currentIndex = index, isPlaying = playing) }
    }

    internal fun updatePlaying(playing: Boolean, note: String? = null) {
        _state.update { it.copy(isPlaying = playing, statusNote = note ?: it.statusNote) }
    }

    internal fun updateSleepRemaining(sec: Int) {
        _state.update { it.copy(sleepTimerRemainingSec = sec) }
    }

    fun play(context: Context, index: Int? = null) {
        val st = _state.value
        if (st.paragraphs.isEmpty()) return
        TtsEngineHelper.stopPreview()
        val target = (index ?: st.currentIndex).coerceIn(0, st.paragraphs.lastIndex)
        _state.update { it.copy(currentIndex = target) }
        val intent = Intent(context, TtsPlaybackService::class.java).apply {
            action = TtsPlaybackService.ACTION_PLAY
            putExtra(TtsPlaybackService.EXTRA_INDEX, target)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
    }

    fun pause(context: Context) {
        if (activeService != null) {
            activeService?.pauseInternal(keepForeground = true)
        } else {
            _state.update { it.copy(isPlaying = false) }
        }
    }

    fun togglePlayPause(context: Context) {
        if (_state.value.isPlaying) pause(context) else play(context)
    }

    fun jumpDelta(context: Context, delta: Int) {
        val st = _state.value
        if (st.paragraphs.isEmpty()) return
        val next = (st.currentIndex + delta).coerceIn(0, st.paragraphs.lastIndex)
        if (st.isPlaying) {
            play(context, next)
        } else {
            _state.update { it.copy(currentIndex = next) }
            st.book?.let { b ->
                AppStorage(context).updateBookProgress(b.uriString, next, st.paragraphs.size)
            }
        }
    }

    fun seekTo(context: Context, index: Int) {
        val st = _state.value
        if (st.paragraphs.isEmpty()) return
        val safe = index.coerceIn(0, st.paragraphs.lastIndex)
        if (st.isPlaying) {
            play(context, safe)
        } else {
            _state.update { it.copy(currentIndex = safe) }
            st.book?.let { b ->
                AppStorage(context).updateBookProgress(b.uriString, safe, st.paragraphs.size)
            }
        }
    }

    fun setSleepTimer(context: Context, minutes: Int) {
        val sec = (minutes * 60).coerceAtLeast(0)
        _state.update { it.copy(sleepTimerRemainingSec = sec) }
        activeService?.resetSleepTimer(sec)
    }

    fun reloadTtsSettings(context: Context) {
        activeService?.reloadTtsConfig()
    }
}

class TtsPlaybackService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var storage: AppStorage
    private lateinit var audioManager: AudioManager
    private lateinit var mediaSession: MediaSessionCompat

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var activeEnginePkg: String = ""
    private var currentSettings: ReaderSettings = ReaderSettings()
    private var currentRules: List<PronunciationRule> = emptyList()
    private var pausedByAudioFocus = false
    private var focusRequest: AudioFocusRequest? = null
    private var sleepRunnable: Runnable? = null
    private var nextSpeakRunnable: Runnable? = null

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (PlaybackController.state.value.isPlaying) {
                    pausedByAudioFocus = true
                    pauseInternal(keepForeground = true)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                pausedByAudioFocus = false
                pauseInternal(keepForeground = true)
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (pausedByAudioFocus) {
                    pausedByAudioFocus = false
                    startSpeakingFrom(PlaybackController.state.value.currentIndex)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        PlaybackController.activeService = this
        storage = AppStorage(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        createNotificationChannel()
        initMediaSession()
        reloadTtsConfig()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        MediaButtonReceiver.handleIntent(mediaSession, intent)
        when (intent?.action) {
            ACTION_PLAY -> {
                val idx = intent.getIntExtra(EXTRA_INDEX, PlaybackController.state.value.currentIndex)
                startForeground(NOTIF_ID, buildNotification(isPlaying = true))
                startSpeakingFrom(idx)
            }
            ACTION_PAUSE -> pauseInternal(keepForeground = true)
            ACTION_NEXT -> PlaybackController.jumpDelta(this, 5)
            ACTION_PREV -> PlaybackController.jumpDelta(this, -5)
            ACTION_STOP -> {
                pauseInternal(keepForeground = false)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        clearPendingCallbacks()
        abandonAudioFocus()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        mediaSession.release()
        if (PlaybackController.activeService === this) {
            PlaybackController.activeService = null
        }
        PlaybackController.updatePlaying(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    fun reloadTtsConfig() {
        currentSettings = storage.getSettings()
        currentRules = storage.getPronunciationRules()
        val desiredEngine = currentSettings.enginePackage
        if (tts == null || desiredEngine != activeEnginePkg) {
            initTts(desiredEngine)
        } else if (ttsReady) {
            applyVoiceAndParams()
        }
    }

    private fun initTts(enginePkg: String) {
        ttsReady = false
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        activeEnginePkg = enginePkg
        val listener = TextToSpeech.OnInitListener { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                tts?.language = Locale.KOREAN
                val engines = TtsEngineHelper.listEngines(tts)
                val voices = TtsEngineHelper.listKoreanVoices(tts)
                PlaybackController.updateAvailableEnginesAndVoices(engines, voices)
                applyVoiceAndParams()
                attachUtteranceListener()
                if (PlaybackController.state.value.isPlaying) {
                    speakCurrentParagraph()
                }
            } else {
                PlaybackController.updatePlaying(false, "TTS 엔진 초기화 실패")
            }
        }
        tts = if (enginePkg.isNotBlank()) {
            TextToSpeech(this, listener, enginePkg)
        } else {
            TextToSpeech(this, listener)
        }
    }

    private fun applyVoiceAndParams() {
        val engine = tts ?: return
        if (currentSettings.voiceName.isNotBlank()) {
            runCatching { engine.voices?.find { it.name == currentSettings.voiceName } }
                .getOrNull()?.let { engine.voice = it }
        } else {
            TtsEngineHelper.pickBestOfflineKoreanVoice(engine)?.let { engine.voice = it }
        }
        engine.setSpeechRate(currentSettings.speed.coerceIn(0.8f, 2.5f))
        engine.setPitch(currentSettings.pitch.coerceIn(0.6f, 1.4f))
    }

    private fun attachUtteranceListener() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                handler.post {
                    if (!PlaybackController.state.value.isPlaying) return@post
                    val st = PlaybackController.state.value
                    val next = st.currentIndex + 1
                    if (next < st.paragraphs.size) {
                        PlaybackController.updateIndex(next, true)
                        if (next % 5 == 0) {
                            st.book?.let { b ->
                                storage.updateBookProgress(b.uriString, next, st.paragraphs.size)
                            }
                        }
                        updateMediaSessionAndNotif(isPlaying = true)
                        val delay = currentSettings.paragraphPauseMs.coerceIn(0L, 1200L)
                        nextSpeakRunnable?.let { handler.removeCallbacks(it) }
                        val r = Runnable { speakCurrentParagraph() }
                        nextSpeakRunnable = r
                        handler.postDelayed(r, delay)
                    } else {
                        pauseInternal(keepForeground = true)
                        PlaybackController.updatePlaying(false, "마지막 문단까지 모두 읽었습니다.")
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                handler.post {
                    if (PlaybackController.state.value.isPlaying) {
                        val next = PlaybackController.state.value.currentIndex + 1
                        if (next < PlaybackController.state.value.paragraphs.size) {
                            PlaybackController.updateIndex(next, true)
                            speakCurrentParagraph()
                        } else {
                            pauseInternal(keepForeground = true)
                        }
                    }
                }
            }
        })
    }

    private fun startSpeakingFrom(index: Int) {
        val st = PlaybackController.state.value
        if (st.paragraphs.isEmpty()) return
        if (!requestAudioFocus()) {
            PlaybackController.updatePlaying(false, "오디오 포커스를 얻을 수 없습니다.")
            return
        }
        currentSettings = storage.getSettings()
        currentRules = storage.getPronunciationRules()
        val safe = index.coerceIn(0, st.paragraphs.lastIndex)
        PlaybackController.updateIndex(safe, true)
        st.book?.let { storage.updateBookProgress(it.uriString, safe, st.paragraphs.size) }
        updateMediaSessionAndNotif(isPlaying = true)
        if (ttsReady) {
            applyVoiceAndParams()
            speakCurrentParagraph()
        }
        val rem = PlaybackController.state.value.sleepTimerRemainingSec
        if (rem > 0) resetSleepTimer(rem)
    }

    private fun speakCurrentParagraph() {
        val st = PlaybackController.state.value
        if (!st.isPlaying || !ttsReady || st.paragraphs.isEmpty()) return
        val idx = st.currentIndex.coerceIn(0, st.paragraphs.lastIndex)
        val raw = st.paragraphs[idx]
        val spoken = TxtParser.applyRulesForSpeech(raw, currentRules, currentSettings.skipSymbols)
        if (spoken.isBlank()) {
            val next = idx + 1
            if (next < st.paragraphs.size) {
                PlaybackController.updateIndex(next, true)
                speakCurrentParagraph()
            } else {
                pauseInternal(keepForeground = true)
            }
            return
        }
        tts?.speak(spoken, TextToSpeech.QUEUE_FLUSH, Bundle(), "p_$idx")
    }

    fun pauseInternal(keepForeground: Boolean) {
        clearPendingCallbacks()
        runCatching { tts?.stop() }
        val st = PlaybackController.state.value
        st.book?.let { storage.updateBookProgress(it.uriString, st.currentIndex, st.paragraphs.size) }
        PlaybackController.updatePlaying(false)
        if (keepForeground) {
            updateMediaSessionAndNotif(isPlaying = false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_DETACH)
            }
        } else {
            abandonAudioFocus()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
    }

    fun resetSleepTimer(seconds: Int) {
        sleepRunnable?.let { handler.removeCallbacks(it) }
        if (seconds <= 0) {
            PlaybackController.updateSleepRemaining(0)
            return
        }
        PlaybackController.updateSleepRemaining(seconds)
        val tick = object : Runnable {
            override fun run() {
                val cur = PlaybackController.state.value.sleepTimerRemainingSec
                if (!PlaybackController.state.value.isPlaying || cur <= 0) {
                    PlaybackController.updateSleepRemaining(0)
                    return
                }
                val next = cur - 1
                PlaybackController.updateSleepRemaining(next)
                if (next <= 0) {
                    pauseInternal(keepForeground = false)
                    PlaybackController.updatePlaying(false, "수면 타이머로 재생을 종료했습니다.")
                } else {
                    handler.postDelayed(this, 1000L)
                }
            }
        }
        sleepRunnable = tick
        handler.postDelayed(tick, 1000L)
    }

    private fun clearPendingCallbacks() {
        nextSpeakRunnable?.let { handler.removeCallbacks(it) }
        sleepRunnable?.let { handler.removeCallbacks(it) }
    }

    private fun requestAudioFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setOnAudioFocusChangeListener(audioFocusListener)
                .build()
            focusRequest = req
            audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                audioFocusListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(audioFocusListener)
        }
    }

    private fun initMediaSession() {
        mediaSession = MediaSessionCompat(this, "SanggiTTLReaderSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() {
                    startForeground(NOTIF_ID, buildNotification(isPlaying = true))
                    startSpeakingFrom(PlaybackController.state.value.currentIndex)
                }
                override fun onPause() = pauseInternal(keepForeground = true)
                override fun onSkipToNext() = PlaybackController.jumpDelta(this@TtsPlaybackService, 5)
                override fun onSkipToPrevious() = PlaybackController.jumpDelta(this@TtsPlaybackService, -5)
                override fun onStop() {
                    pauseInternal(keepForeground = false)
                    stopSelf()
                }
            })
            isActive = true
        }
    }

    private fun updateMediaSessionAndNotif(isPlaying: Boolean) {
        val st = PlaybackController.state.value
        val stateCode = if (isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_STOP
                )
                .setState(stateCode, st.currentIndex.toLong(), currentSettings.speed)
                .build()
        )
        mediaSession.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, st.book?.title ?: "상기TTL리더")
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "${st.currentIndex + 1} / ${st.paragraphs.size} 문단")
                .build()
        )
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(isPlaying))
    }

    private fun buildNotification(isPlaying: Boolean): Notification {
        val st = PlaybackController.state.value
        val title = st.book?.title ?: "상기TTL리더"
        val pct = if (st.paragraphs.size <= 1) 0 else ((st.currentIndex.toFloat() / (st.paragraphs.size - 1)) * 100f).toInt()
        val subtitle = "${st.currentIndex + 1}/${st.paragraphs.size} 문단 ($pct%) · ${String.format("%.2fx", currentSettings.speed)}"

        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val prevPi = servicePi(ACTION_PREV, 1)
        val togglePi = servicePi(if (isPlaying) ACTION_PAUSE else ACTION_PLAY, 2)
        val nextPi = servicePi(ACTION_NEXT, 3)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openIntent)
            .setOngoing(isPlaying)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_rew, "이전", prevPi)
            .addAction(
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (isPlaying) "일시정지" else "재생",
                togglePi
            )
            .addAction(android.R.drawable.ic_media_ff, "다음", nextPi)
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun servicePi(action: String, reqCode: Int): PendingIntent {
        val intent = Intent(this, TtsPlaybackService::class.java).apply { this.action = action }
        return PendingIntent.getService(this, reqCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                "소설 낭독 재생 컨트롤",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(ch)
        }
    }

    companion object {
        const val CHANNEL_ID = "sanggi_ttl_playback"
        const val NOTIF_ID = 7001
        const val ACTION_PLAY = "com.sanggi.ttlreader.ACTION_PLAY"
        const val ACTION_PAUSE = "com.sanggi.ttlreader.ACTION_PAUSE"
        const val ACTION_NEXT = "com.sanggi.ttlreader.ACTION_NEXT"
        const val ACTION_PREV = "com.sanggi.ttlreader.ACTION_PREV"
        const val ACTION_STOP = "com.sanggi.ttlreader.ACTION_STOP"
        const val EXTRA_INDEX = "extra_index"
    }
}
