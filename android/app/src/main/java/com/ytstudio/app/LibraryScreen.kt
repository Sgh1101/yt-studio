package com.ytstudio.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import java.io.File

@Composable
fun LibraryScreen(
    ui: UiState,
    vm: MainViewModel,
) {
    val tds = LocalTdsColors.current
    val context = LocalContext.current

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("저장한 파일", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = tds.textPrimary)
                    Surface(shape = RoundedCornerShape(999.dp), color = tds.blue50) {
                        Text(
                            "${ui.tasks.size}",
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = tds.blue500,
                        )
                    }
                }
                TdsWeakButton(
                    text = if (ui.isUpdatingEngine) "업데이트 중..." else "엔진 업데이트",
                    onClick = { vm.updateYtDlpEngine() },
                    enabled = !ui.isUpdatingEngine,
                )
            }
        }

        if (ui.tasks.isEmpty()) {
            item {
                TdsCard(padding = PaddingValues(32.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("📥", fontSize = 30.sp)
                        Text("아직 저장한 파일이 없어요", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = tds.textPrimary)
                        Text(
                            "유튜브 링크를 불러와 음원이나 영상을 받아보세요.\n받은 파일은 갤러리·뮤직 앱에도 자동 저장돼요.",
                            fontSize = 13.sp,
                            color = tds.textMuted,
                            lineHeight = 19.sp,
                        )
                    }
                }
            }
        } else {
            items(ui.tasks, key = { it.id }) { task ->
                val isActive = task.status == TaskStatus.QUEUED || task.status == TaskStatus.RUNNING || task.status == TaskStatus.PROCESSING
                val isDone = task.status == TaskStatus.COMPLETED
                val isErr = task.status == TaskStatus.ERROR || task.status == TaskStatus.CANCELLED

                TdsCard(padding = PaddingValues(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (task.thumbnailUrl.isNotBlank()) {
                            AsyncImage(
                                model = task.thumbnailUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(width = 58.dp, height = 42.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(tds.control),
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(width = 58.dp, height = 42.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (task.mode == MediaMode.AUDIO) tds.blue50 else tds.red50),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(if (task.mode == MediaMode.AUDIO) "🎵" else "🎬", fontSize = 18.sp)
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                task.title,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = tds.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TagPill(
                                    text = "${if (task.mode == MediaMode.AUDIO) "음원" else "영상"} ${task.format.uppercase()}",
                                    bg = if (task.mode == MediaMode.AUDIO) tds.blue50 else tds.red50,
                                    fg = if (task.mode == MediaMode.AUDIO) tds.blue500 else tds.red500,
                                )
                                if (task.trimLabel != null) {
                                    TagPill(task.trimLabel, tds.amber50, tds.amber600)
                                }
                                if (task.fileSizeBytes > 0) {
                                    TagPill(formatFileSize(task.fileSizeBytes), tds.control, tds.textSecondary)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    LinearProgressIndicator(
                        progress = { if (isDone) 1f else (task.progress / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = when {
                            isDone -> tds.green600
                            isErr -> tds.red500
                            else -> tds.blue500
                        },
                        trackColor = tds.control,
                    )

                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(task.stageLabel, fontSize = 12.sp, color = tds.textMuted)
                        if (isActive) {
                            Text("${task.progress.toInt()}%", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = tds.blue500)
                        }
                    }

                    if (task.error != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(task.error, fontSize = 12.sp, color = tds.red500, fontWeight = FontWeight.Medium)
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (isDone && task.localPath != null) {
                            val file = File(task.localPath)
                            TdsWeakButton(
                                "재생",
                                onClick = {
                                    runCatching { context.startActivity(MediaStoreHelper.openFileIntent(context, file)) }
                                        .onFailure { vm.showToast("재생할 앱을 찾지 못했어요") }
                                },
                                blueTint = true,
                            )
                            if (task.format.lowercase() != "gif") {
                                TdsWeakButton("편집", onClick = { vm.loadTaskIntoEditor(task) })
                            }
                            TdsWeakButton(
                                "공유",
                                onClick = {
                                    runCatching { context.startActivity(MediaStoreHelper.shareFileIntent(context, file)) }
                                },
                            )
                            Spacer(Modifier.weight(1f))
                            TdsWeakButton("삭제", onClick = { vm.deleteTask(task) })
                        } else if (isActive) {
                            TdsWeakButton("취소", onClick = { vm.cancelTask(task.id) })
                        } else {
                            Spacer(Modifier.weight(1f))
                            TdsWeakButton("삭제", onClick = { vm.deleteTask(task) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TagPill(text: String, bg: Color, fg: Color) {
    Surface(shape = RoundedCornerShape(7.dp), color = bg) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
        )
    }
}
