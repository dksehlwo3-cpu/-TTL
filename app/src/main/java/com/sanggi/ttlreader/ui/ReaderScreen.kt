package com.sanggi.ttlreader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sanggi.ttlreader.tts.PlaybackController
import com.sanggi.ttlreader.tts.PlaybackUiState
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    appState: ReaderAppState,
    playback: PlaybackUiState,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onSearch: (String) -> Unit
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    var showSearchDialog by remember { mutableStateOf(false) }
    var showChaptersSheet by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var isScreenLocked by remember { mutableStateOf(false) }

    // Auto-scroll smoothly when playing moves to a new paragraph
    LaunchedEffect(playback.currentIndex, playback.isPlaying) {
        if (playback.paragraphs.isNotEmpty()) {
            val target = playback.currentIndex.coerceIn(0, playback.paragraphs.lastIndex)
            val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == target }
            if (!visible || playback.isPlaying) {
                listState.animateScrollToItem((target - 1).coerceAtLeast(0))
            }
        }
    }

    val total = playback.paragraphs.size.coerceAtLeast(1)
    val pct = if (total <= 1) 0 else ((playback.currentIndex.toFloat() / (total - 1)) * 100f).toInt().coerceIn(0, 100)

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, enabled = !isScreenLocked) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "서재로")
                    }
                },
                title = {
                    Text(
                        text = playback.book?.title ?: "상기TTL리더",
                        maxLines = 1,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        modifier = Modifier.basicMarquee()
                    )
                },
                actions = {
                    IconButton(onClick = { showSearchDialog = true }, enabled = !isScreenLocked) {
                        Icon(Icons.Default.Search, contentDescription = "단어 검색")
                    }
                    IconButton(onClick = { showChaptersSheet = true }, enabled = !isScreenLocked) {
                        Icon(Icons.AutoMirrored.Filled.FormatListBulleted, contentDescription = "목차")
                    }
                    IconButton(onClick = { isScreenLocked = !isScreenLocked }) {
                        Icon(
                            if (isScreenLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                            contentDescription = "화면 잠금",
                            tint = if (isScreenLocked) MaterialTheme.colorScheme.primary else LocalContentColor.current
                        )
                    }
                    IconButton(onClick = onOpenSettings, enabled = !isScreenLocked) {
                        Icon(Icons.Default.Settings, contentDescription = "음성 설정")
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 3.dp,
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = { showJumpDialog = true },
                            enabled = !isScreenLocked,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${playback.currentIndex + 1} / $total 문단 ($pct%) · 이동",
                                fontSize = 12.sp
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            AssistChip(
                                onClick = { if (!isScreenLocked) onOpenSettings() },
                                label = { Text("${String.format("%.2f", appState.settings.speed)}x", fontSize = 12.sp) }
                            )
                            AssistChip(
                                onClick = { if (!isScreenLocked) showSleepDialog = true },
                                leadingIcon = { Icon(Icons.Default.Bedtime, contentDescription = null, modifier = Modifier.size(15.dp)) },
                                label = {
                                    val rem = playback.sleepTimerRemainingSec
                                    Text(
                                        text = if (rem > 0) "${rem / 60}분" else "수면",
                                        fontSize = 12.sp
                                    )
                                }
                            )
                        }
                    }

                    Slider(
                        value = playback.currentIndex.toFloat(),
                        onValueChange = { v ->
                            if (!isScreenLocked) PlaybackController.seekTo(context, v.toInt())
                        },
                        valueRange = 0f..(total - 1).coerceAtLeast(1).toFloat(),
                        enabled = !isScreenLocked
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { if (!isScreenLocked) PlaybackController.jumpDelta(context, -5) }) {
                            Icon(Icons.Default.FastRewind, contentDescription = "이전 5문단", modifier = Modifier.size(30.dp))
                        }
                        FilledIconButton(
                            onClick = { PlaybackController.togglePlayPause(context) },
                            modifier = Modifier.size(54.dp)
                        ) {
                            Icon(
                                if (playback.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (playback.isPlaying) "일시정지" else "재생",
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        IconButton(onClick = { if (!isScreenLocked) PlaybackController.jumpDelta(context, 5) }) {
                            Icon(Icons.Default.FastForward, contentDescription = "다음 5문단", modifier = Modifier.size(30.dp))
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(playback.paragraphs) { idx, para ->
                    val isCurrent = idx == playback.currentIndex
                    Text(
                        text = para,
                        fontSize = appState.settings.fontSizeSp.sp,
                        lineHeight = (appState.settings.fontSizeSp * 1.6f).sp,
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onBackground
                        },
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                } else Color.Transparent,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable(enabled = !isScreenLocked) {
                                PlaybackController.play(context, idx)
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }

            if (isScreenLocked) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp)
                ) {
                    Text(
                        text = "화면 터치 잠금 중 (상단 🔒 누르면 해제)",
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }

    // 단어 검색 다이얼로그
    if (showSearchDialog) {
        var q by remember { mutableStateOf(appState.searchQuery) }
        AlertDialog(
            onDismissRequest = { showSearchDialog = false },
            title = { Text("단어 · 문장 검색") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = q,
                            onValueChange = { q = it },
                            label = { Text("검색어 입력") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { onSearch(q) }),
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = { onSearch(q) }) { Text("검색") }
                    }
                    Text(
                        text = "검색 결과 ${appState.searchHits.size}건",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyColumn(modifier = Modifier.heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(appState.searchHits) { hit ->
                            Card(
                                onClick = {
                                    PlaybackController.seekTo(context, hit.paragraphIndex)
                                    scope.launch { listState.scrollToItem(hit.paragraphIndex) }
                                    showSearchDialog = false
                                },
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            ) {
                                Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                    Text(
                                        text = "${hit.paragraphIndex + 1}번째 문단 (${hit.percent}%)",
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(text = hit.snippet, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSearchDialog = false }) { Text("닫기") }
            }
        )
    }

    // 목차(화수) 시트
    if (showChaptersSheet) {
        ModalBottomSheet(onDismissRequest = { showChaptersSheet = false }) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
                Text("목차 (${playback.chapters.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                if (playback.chapters.isEmpty()) {
                    Text("자동 인식된 목차(화/장)가 없습니다. 단어 검색이나 진행률 이동을 이용해 주세요.", style = MaterialTheme.typography.bodySmall)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(playback.chapters) { ch ->
                            TextButton(
                                onClick = {
                                    PlaybackController.seekTo(context, ch.paragraphIndex)
                                    scope.launch { listState.scrollToItem(ch.paragraphIndex) }
                                    showChaptersSheet = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = ch.title,
                                    modifier = Modifier.fillMaxWidth(),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 페이지(%) / 문단 번호 점프
    if (showJumpDialog) {
        var pctInput by remember { mutableStateOf(pct.toString()) }
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("위치 이동 (%)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("0 ~ 100% 사이 숫자를 입력하면 해당 위치로 바로 이동합니다.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = pctInput,
                        onValueChange = { pctInput = it.filter { ch -> ch.isDigit() } },
                        label = { Text("진행률 (%)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val p = (pctInput.toIntOrNull() ?: pct).coerceIn(0, 100)
                    val idx = ((p / 100f) * (total - 1)).toInt().coerceIn(0, total - 1)
                    PlaybackController.seekTo(context, idx)
                    scope.launch { listState.scrollToItem(idx) }
                    showJumpDialog = false
                }) { Text("이동") }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) { Text("취소") }
            }
        )
    }

    // 수면 타이머
    if (showSleepDialog) {
        AlertDialog(
            onDismissRequest = { showSleepDialog = false },
            title = { Text("수면 타이머") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "타이머 끄기", 15 to "15분 후 정지", 30 to "30분 후 정지", 60 to "60분 후 정지").forEach { (min, lbl) ->
                        OutlinedButton(
                            onClick = {
                                PlaybackController.setSleepTimer(context, min)
                                showSleepDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(lbl) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSleepDialog = false }) { Text("닫기") }
            }
        )
    }
}
