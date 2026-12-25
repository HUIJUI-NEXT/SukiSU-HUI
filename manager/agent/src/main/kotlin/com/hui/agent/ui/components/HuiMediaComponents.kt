package com.hui.agent.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hui.agent.core.media.MediaAsset
import com.hui.agent.core.media.MediaAssetKind
import com.hui.agent.ui.theme.HuiCodeTextStyle
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalHuiSemanticColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.hui.agent.ui.components.HuiNeuCard

/**
 * MediaForge · 缩略图：优先 thumbnailPath，其次 localPath；在 IO 线程 decodeFile（主线程不做 IO）。
 * 无图 / 视频无缩略图时显示占位符（不假装有图）。
 */
@Composable
fun HuiMediaThumb(asset: MediaAsset, modifier: Modifier = Modifier) {
    val file = asset.thumbnailPath ?: asset.localPath
    val bmp by produceState<android.graphics.Bitmap?>(initialValue = null, file) {
        value = if (file == null) null else withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(file) }.getOrNull()
        }
    }
    val b = bmp
    if (b != null) {
        Image(bitmap = b.asImageBitmap(), contentDescription = "媒体 ${asset.id}", contentScale = ContentScale.Crop, modifier = modifier)
    } else {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            Text(if (asset.kind == MediaAssetKind.VIDEO) "▶" else "▣", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/**
 * DiffReviewScreen 的“新增媒体”卡：缩略图 + 尺寸/时长 + provider/model + 预估花费；
 * 「保留」写入工作区引用（MediaStore.addReference），「丢弃」只移除引用、不删原文件。
 */
@Composable
fun HuiMediaDiffCard(
    asset: MediaAsset,
    accepted: Boolean,
    onAccept: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sem = LocalHuiSemanticColors.current
    HuiNeuCard(
        modifier.fillMaxWidth(),
        shape = HuiShapes.card,
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(HuiSpacing.sm).huiCardCurveWash(), verticalAlignment = Alignment.CenterVertically) {
            HuiMediaThumb(asset, Modifier.size(64.dp).border(1.dp, MaterialTheme.colorScheme.outlineVariant, HuiShapes.badge))
            Spacer(Modifier.width(HuiSpacing.sm))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("新增媒体", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.width(HuiSpacing.xs))
                    HuiBadge(
                        if (accepted) "已保留引用" else "待决定",
                        if (accepted) sem.success else sem.blocked,
                    )
                }
                Text(
                    "${asset.width}x${asset.height}${asset.durationMs?.let { " · ${it / 1000}s" } ?: ""} · ${asset.bytes / 1024}KB · ${asset.providerId}/${asset.model} · ${asset.meta["costCents"] ?: "0"}c",
                    style = HuiCodeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(asset.localPath ?: asset.remoteUrl ?: "-", style = HuiCodeTextStyle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = onDiscard, enabled = accepted, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("丢弃") }
                TextButton(onClick = onAccept, enabled = !accepted, modifier = Modifier.heightIn(min = HuiSpacing.target)) { Text("保留") }
            }
        }
    }
}
