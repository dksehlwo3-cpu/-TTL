package com.sanggi.ttlreader.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.speech.tts.TextToSpeech
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sanggi.ttlreader.data.AppStorage
import com.sanggi.ttlreader.data.NovelBook
import com.sanggi.ttlreader.data.PronunciationRule
import com.sanggi.ttlreader.data.ReaderSettings
import com.sanggi.ttlreader.data.SearchHit
import com.sanggi.ttlreader.data.TtsPresetType
import com.sanggi.ttlreader.data.TxtParser
import com.sanggi.ttlreader.tts.PlaybackController
import com.sanggi.ttlreader.tts.TtsEngineHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

data class ReaderAppState(
    val books: List<NovelBook> = emptyList(),
    val settings: ReaderSettings = ReaderSettings(),
    val rules: List<PronunciationRule> = emptyList(),
    val isLoadingBook: Boolean = false,
    val errorMessage: String? = null,
    val searchQuery: String = "",
    val searchHits: List<SearchHit> = emptyList()
)

class ReaderViewModel(application: Application) : AndroidViewModel(application) {

    private val storage = AppStorage(application)
    private val _appState = MutableStateFlow(
        ReaderAppState(
            books = storage.getBooks(),
            settings = storage.getSettings(),
            rules = storage.getPronunciationRules()
        )
    )
    val appState: StateFlow<ReaderAppState> = _appState.asStateFlow()
    val playbackState = PlaybackController.state

    private var probeTts: TextToSpeech? = null

    init {
        probeInstalledTts(storage.getSettings().enginePackage)
    }

    fun probeInstalledTts(enginePackage: String = "") {
        runCatching { probeTts?.shutdown() }
        val app = getApplication<Application>()
        lateinit var inst: TextToSpeech
        val listener = TextToSpeech.OnInitListener { status ->
            if (status == TextToSpeech.SUCCESS) {
                inst.language = Locale.KOREAN
                val engines = TtsEngineHelper.listEngines(inst)
                val voices = TtsEngineHelper.listKoreanVoices(inst)
                PlaybackController.updateAvailableEnginesAndVoices(engines, voices)
            }
        }
        inst = if (enginePackage.isNotBlank()) {
            TextToSpeech(app, listener, enginePackage)
        } else {
            TextToSpeech(app, listener)
        }
        probeTts = inst
    }

    fun refreshLibrary() {
        _appState.update {
            it.copy(
                books = storage.getBooks(),
                settings = storage.getSettings(),
                rules = storage.getPronunciationRules()
            )
        }
    }

    fun openUri(uri: Uri, onOpened: () -> Unit) {
        val app = getApplication<Application>()
        runCatching {
            app.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        viewModelScope.launch {
            _appState.update { it.copy(isLoadingBook = true, errorMessage = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val parsed = TxtParser.parseUri(app, uri, storage.getSettings().skipSymbols)
                    val existing = storage.getBooks().find { it.uriString == uri.toString() }
                    val book = NovelBook(
                        uriString = uri.toString(),
                        title = parsed.title,
                        totalParagraphs = parsed.paragraphs.size,
                        lastParagraphIndex = existing?.lastParagraphIndex?.coerceIn(0, parsed.paragraphs.lastIndex) ?: 0,
                        lastOpenedEpochMs = System.currentTimeMillis(),
                        encodingName = parsed.encodingName
                    )
                    storage.saveBook(book)
                    Triple(book, parsed.paragraphs, parsed.chapters)
                }
            }
            result.onSuccess { (book, paragraphs, chapters) ->
                PlaybackController.setLoadedBook(book, paragraphs, chapters)
                _appState.update {
                    it.copy(
                        books = storage.getBooks(),
                        isLoadingBook = false,
                        searchQuery = "",
                        searchHits = emptyList()
                    )
                }
                onOpened()
            }.onFailure { err ->
                _appState.update {
                    it.copy(
                        isLoadingBook = false,
                        errorMessage = "파일을 여는 데 실패했습니다: ${err.message}"
                    )
                }
            }
        }
    }

    fun importFolder(treeUri: Uri) {
        val app = getApplication<Application>()
        runCatching {
            app.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        viewModelScope.launch {
            _appState.update { it.copy(isLoadingBook = true, errorMessage = null) }
            val addedCount = withContext(Dispatchers.IO) {
                val existingMap = storage.getBooks().associateBy { it.uriString }
                val found = mutableListOf<NovelBook>()
                val queue = ArrayDeque<String>()
                queue.add(DocumentsContract.getTreeDocumentId(treeUri))
                var depthGuard = 0
                while (queue.isNotEmpty() && depthGuard < 30) {
                    depthGuard++
                    val parentDocId = queue.removeFirst()
                    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
                    val projection = arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE
                    )
                    runCatching {
                        app.contentResolver.query(childrenUri, projection, null, null, null)?.use { c ->
                            val idIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                            val nameIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                            val mimeIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                            while (c.moveToNext()) {
                                val docId = c.getString(idIdx) ?: continue
                                val name = c.getString(nameIdx) ?: continue
                                val mime = c.getString(mimeIdx) ?: ""
                                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                    queue.add(docId)
                                } else if (name.endsWith(".txt", ignoreCase = true) || mime == "text/plain") {
                                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                    val uriStr = docUri.toString()
                                    if (!existingMap.containsKey(uriStr)) {
                                        found += NovelBook(
                                            uriString = uriStr,
                                            title = name.removeSuffix(".txt").removeSuffix(".TXT"),
                                            totalParagraphs = 0,
                                            lastParagraphIndex = 0,
                                            lastOpenedEpochMs = System.currentTimeMillis(),
                                            encodingName = "대기"
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                found.sortedBy { it.title }.reversed().forEach { storage.saveBook(it) }
                found.size
            }
            _appState.update {
                it.copy(
                    books = storage.getBooks(),
                    isLoadingBook = false,
                    errorMessage = if (addedCount == 0) "새로 추가할 TXT 파일이 폴더에 없습니다." else null
                )
            }
        }
    }

    fun importMultipleUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (uris.size == 1) return
        val app = getApplication<Application>()
        viewModelScope.launch {
            _appState.update { it.copy(isLoadingBook = true, errorMessage = null) }
            withContext(Dispatchers.IO) {
                val existing = storage.getBooks().map { it.uriString }.toSet()
                uris.forEach { uri ->
                    runCatching {
                        app.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }
                    val uriStr = uri.toString()
                    if (uriStr !in existing) {
                        val name = TxtParser.readFileName(app, uri)
                        storage.saveBook(
                            NovelBook(
                                uriString = uriStr,
                                title = name,
                                totalParagraphs = 0,
                                lastParagraphIndex = 0,
                                lastOpenedEpochMs = System.currentTimeMillis(),
                                encodingName = "대기"
                            )
                        )
                    }
                }
            }
            _appState.update { it.copy(books = storage.getBooks(), isLoadingBook = false) }
        }
    }

    fun deleteBook(uriString: String) {
        storage.deleteBook(uriString)
        _appState.update { it.copy(books = storage.getBooks()) }
    }

    fun updateSettings(transform: (ReaderSettings) -> ReaderSettings) {
        val prev = storage.getSettings()
        val next = transform(prev)
        storage.saveSettings(next)
        _appState.update { it.copy(settings = next) }
        if (prev.enginePackage != next.enginePackage) {
            probeInstalledTts(next.enginePackage)
        }
        PlaybackController.reloadTtsSettings(getApplication())
    }

    fun applyPreset(preset: TtsPresetType) {
        updateSettings {
            it.copy(
                speed = preset.speed,
                pitch = preset.pitch,
                paragraphPauseMs = preset.pauseMs,
                selectedPreset = preset
            )
        }
    }

    fun previewPreset(preset: TtsPresetType) {
        val s = _appState.value.settings
        PlaybackController.pause(getApplication())
        TtsEngineHelper.previewPreset(
            context = getApplication(),
            preset = preset,
            enginePackage = s.enginePackage,
            voiceName = s.voiceName
        )
    }

    fun addPronunciationRule(target: String, replacement: String) {
        val t = target.trim()
        val r = replacement.trim()
        if (t.isBlank()) return
        val list = storage.getPronunciationRules().toMutableList()
        list.removeAll { it.target == t }
        list.add(0, PronunciationRule(id = "r_${System.currentTimeMillis()}", target = t, replacement = r))
        storage.savePronunciationRules(list)
        _appState.update { it.copy(rules = list) }
        PlaybackController.reloadTtsSettings(getApplication())
    }

    fun deletePronunciationRule(id: String) {
        val list = storage.getPronunciationRules().filterNot { it.id == id }
        storage.savePronunciationRules(list)
        _appState.update { it.copy(rules = list) }
        PlaybackController.reloadTtsSettings(getApplication())
    }

    fun runSearch(query: String) {
        val paragraphs = playbackState.value.paragraphs
        val hits = TxtParser.search(paragraphs, query)
        _appState.update { it.copy(searchQuery = query, searchHits = hits) }
    }

    fun clearError() {
        _appState.update { it.copy(errorMessage = null) }
    }

    override fun onCleared() {
        TtsEngineHelper.stopPreview()
        runCatching { probeTts?.shutdown() }
        super.onCleared()
    }
}
