package com.sanggi.ttlreader.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sanggi.ttlreader.data.PronunciationRule
import com.sanggi.ttlreader.data.ReaderSettings
import com.sanggi.ttlreader.data.TtsEngineOption
import com.sanggi.ttlreader.data.TtsPresetType
import com.sanggi.ttlreader.data.TtsVoiceOption
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TtsSettingsSheet(
    settings: ReaderSettings,
    rules: List<PronunciationRule>,
    engines: List<TtsEngineOption>,
    voices: List<TtsVoiceOption>,
    onApplyPreset: (TtsPresetType) -> Unit,
    onPreviewPreset: (TtsPresetType) -> Unit,
    onUpdateSettings: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onAddRule: (String, String) -> Unit,
    onDeleteRule: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var ruleTarget by remember { mutableStateOf("") }
    var ruleReplacement by remember { mutableStateOf("") }
    var voiceMenuOpen by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "음성 · 속도 · 읽기 설정",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            // 1. 최적 3가지 자동 추천 + 미리듣기
            Text(
                text = "추천 낭독 스타일 3가지 (미리듣기 후 바로 선택)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            TtsPresetType.entries.forEach { preset ->
                val isSelected = settings.selectedPreset == preset
                Card(
                    onClick = { onApplyPreset(preset) },
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isSelected) "✓ ${preset.title}" else preset.title,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = preset.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = { onPreviewPreset(preset) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("미리듣기", fontSize = 12.sp)
                        }
                    }
                }
            }

            // 2. 세부 속도 / 톤 / 문단 쉼 조절
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("읽기 속도", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("${String.format("%.2f", settings.speed)}x", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(1.25f, 1.45f, 1.65f, 1.85f, 2.10f).forEach { sp ->
                            FilterChip(
                                selected = kotlin.math.abs(settings.speed - sp) < 0.03f,
                                onClick = {
                                    onUpdateSettings { it.copy(speed = sp, selectedPreset = null) }
                                },
                                label = { Text("${String.format("%.2f", sp)}x", fontSize = 12.sp) }
                            )
                        }
                    }
                    Slider(
                        value = settings.speed,
                        onValueChange = { v ->
                            val snapped = (v * 20f).roundToInt() / 20f
                            onUpdateSettings { it.copy(speed = snapped, selectedPreset = null) }
                        },
                        valueRange = 1.0f..2.5f
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("목소리 톤 (낮을수록 차분함)", fontSize = 13.sp)
                        Text(String.format("%.2f", settings.pitch), color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = settings.pitch,
                        onValueChange = { v ->
                            val snapped = (v * 20f).roundToInt() / 20f
                            onUpdateSettings { it.copy(pitch = snapped, selectedPreset = null) }
                        },
                        valueRange = 0.75f..1.25f
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("문단 끝 쉬는 시간", fontSize = 13.sp)
                        Text("${settings.paragraphPauseMs}ms", color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = settings.paragraphPauseMs.toFloat(),
                        onValueChange = { v ->
                            val snapped = ((v / 50f).roundToInt() * 50L).coerceIn(0L, 1000L)
                            onUpdateSettings { it.copy(paragraphPauseMs = snapped, selectedPreset = null) }
                        },
                        valueRange = 0f..1000f
                    )
                }
            }

            // 3. 엔진 & 여성 목소리 선택
            if (engines.isNotEmpty() || voices.isNotEmpty()) {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("TTS 엔진 & 한국어 음성", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        if (engines.isNotEmpty()) {
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = settings.enginePackage.isBlank(),
                                    onClick = { onUpdateSettings { it.copy(enginePackage = "", voiceName = "") } },
                                    label = { Text("기본 자동") }
                                )
                                engines.forEach { eng ->
                                    FilterChip(
                                        selected = settings.enginePackage == eng.packageName,
                                        onClick = { onUpdateSettings { it.copy(enginePackage = eng.packageName, voiceName = "") } },
                                        label = { Text(eng.label, fontSize = 12.sp) }
                                    )
                                }
                            }
                        }
                        if (voices.isNotEmpty()) {
                            Box {
                                val currentLabel = voices.find { it.name == settings.voiceName }?.displayLabel
                                    ?: "자동 추천 (최적 오프라인 여성 음성)"
                                OutlinedButton(
                                    onClick = { voiceMenuOpen = true },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(currentLabel, maxLines = 1)
                                }
                                DropdownMenu(
                                    expanded = voiceMenuOpen,
                                    onDismissRequest = { voiceMenuOpen = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("자동 추천 (최적 오프라인 여성 음성)") },
                                        onClick = {
                                            onUpdateSettings { it.copy(voiceName = "") }
                                            voiceMenuOpen = false
                                        }
                                    )
                                    voices.forEach { v ->
                                        DropdownMenuItem(
                                            text = { Text(v.displayLabel) },
                                            onClick = {
                                                onUpdateSettings { it.copy(voiceName = v.name) }
                                                voiceMenuOpen = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 4. 화면 및 필터 옵션
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("구분선(===, ---) 및 URL 건너뛰기", fontSize = 13.sp)
                        Switch(
                            checked = settings.skipSymbols,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(skipSymbols = v) } }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("OLED 완전 블랙 다크모드 (절전)", fontSize = 13.sp)
                        Switch(
                            checked = settings.oledDarkMode,
                            onCheckedChange = { v -> onUpdateSettings { it.copy(oledDarkMode = v) } }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("글자 크기 (${settings.fontSizeSp}sp)", fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = { onUpdateSettings { it.copy(fontSizeSp = (it.fontSizeSp - 2).coerceAtLeast(14)) } },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                            ) { Text("-") }
                            OutlinedButton(
                                onClick = { onUpdateSettings { it.copy(fontSizeSp = (it.fontSizeSp + 2).coerceAtMost(28)) } },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                            ) { Text("+") }
                        }
                    }
                }
            }

            // 5. 발음 교정 사전
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("단어 발음 교정 (치환 사전)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = ruleTarget,
                            onValueChange = { ruleTarget = it },
                            label = { Text("원래 단어") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = ruleReplacement,
                            onValueChange = { ruleReplacement = it },
                            label = { Text("읽을 발음") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                onAddRule(ruleTarget, ruleReplacement)
                                ruleTarget = ""
                                ruleReplacement = ""
                            },
                            enabled = ruleTarget.isNotBlank()
                        ) { Text("추가") }
                    }
                    rules.forEach { rule ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("${rule.target} → ${rule.replacement.ifBlank { "(건너뜀)" }}", fontSize = 13.sp)
                            IconButton(onClick = { onDeleteRule(rule.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "삭제", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
