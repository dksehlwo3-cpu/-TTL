package com.sanggi.ttlreader

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sanggi.ttlreader.tts.TtsEngineHelper
import com.sanggi.ttlreader.ui.LibraryScreen
import com.sanggi.ttlreader.ui.ReaderScreen
import com.sanggi.ttlreader.ui.ReaderViewModel
import com.sanggi.ttlreader.ui.SanggiReaderTheme
import com.sanggi.ttlreader.ui.TtsSettingsSheet

class MainActivity : ComponentActivity() {

    private val viewModel: ReaderViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val appState by viewModel.appState.collectAsStateWithLifecycle()
            val playback by viewModel.playbackState.collectAsStateWithLifecycle()

            var showReader by remember { mutableStateOf(false) }
            var showSettingsSheet by remember { mutableStateOf(false) }

            val notifLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { }

            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val granted = ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!granted) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            }

            LaunchedEffect(playback.isPlaying, appState.settings.keepScreenOnWhilePlaying) {
                if (playback.isPlaying && appState.settings.keepScreenOnWhilePlaying) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            val filePickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenMultipleDocuments()
            ) { uris ->
                if (uris.size == 1) {
                    viewModel.openUri(uris.first()) { showReader = true }
                } else if (uris.size > 1) {
                    viewModel.importMultipleUris(uris)
                }
            }

            val folderPickerLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocumentTree()
            ) { treeUri ->
                if (treeUri != null) {
                    viewModel.importFolder(treeUri)
                }
            }

            SanggiReaderTheme(oledDark = appState.settings.oledDarkMode) {
                if (showReader && playback.book != null) {
                    ReaderScreen(
                        appState = appState,
                        playback = playback,
                        onBack = {
                            viewModel.refreshLibrary()
                            showReader = false
                        },
                        onOpenSettings = { showSettingsSheet = true },
                        onSearch = viewModel::runSearch
                    )
                } else {
                    LibraryScreen(
                        appState = appState,
                        onPickTxtFiles = { filePickerLauncher.launch(arrayOf("text/plain", "text/*")) },
                        onPickFolder = { folderPickerLauncher.launch(null) },
                        onOpenBook = { uri -> viewModel.openUri(uri) { showReader = true } },
                        onDeleteBook = viewModel::deleteBook,
                        onOpenSettings = { showSettingsSheet = true }
                    )
                }

                if (showSettingsSheet) {
                    TtsSettingsSheet(
                        settings = appState.settings,
                        rules = appState.rules,
                        engines = playback.engines,
                        voices = playback.voices,
                        onApplyPreset = viewModel::applyPreset,
                        onPreviewPreset = viewModel::previewPreset,
                        onUpdateSettings = viewModel::updateSettings,
                        onAddRule = viewModel::addPronunciationRule,
                        onDeleteRule = viewModel::deletePronunciationRule,
                        onDismiss = {
                            TtsEngineHelper.stopPreview()
                            showSettingsSheet = false
                        }
                    )
                }

                appState.errorMessage?.let { msg ->
                    AlertDialog(
                        onDismissRequest = viewModel::clearError,
                        title = { Text("알림") },
                        text = { Text(msg) },
                        confirmButton = {
                            TextButton(onClick = viewModel::clearError) { Text("확인") }
                        }
                    )
                }
            }
        }
    }
}
