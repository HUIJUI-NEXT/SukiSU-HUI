package com.hui.agent.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hui.agent.ui.components.HuiBadge
import com.hui.agent.ui.components.HuiGlyph
import com.hui.agent.ui.components.HuiGlyphKey
import com.hui.agent.ui.components.HuiNeuCard
import com.hui.agent.ui.components.HuiScreenHeader
import com.hui.agent.ui.components.huiCardCurveWash
import com.hui.agent.ui.neu.HuiGlassSurface
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalHuiSemanticColors

/** 赞助地址：主入口 + 备用入口（同属 huijui123neo.github.io）。 */
object HuiSponsorLinks {
    const val MAIN = "https://huijui123neo.github.io/"
    const val BACKUP = "https://huijui123neo.github.io/donate-site/"
}

private fun openExternal(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** 关于 HUI Agent：产品介绍 + 特性 + 赞助入口（主 / 备用）+ 闭源声明。 */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val sem = LocalHuiSemanticColors.current
    val version = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "2.0.0"
    }
    val logoRes = com.hui.agent.R.drawable.ic_hui_logo

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = HuiSpacing.md),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.sm),
    ) {
        Spacer(Modifier.height(HuiSpacing.xs))
        HuiScreenHeader(title = "关于", subtitle = "HUI Agent · 本机独立编码 Agent", onBack = onBack)

        // —— Hero ——
        HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card) {
            Row(
                Modifier.fillMaxWidth().padding(HuiSpacing.md).huiCardCurveWash(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HuiSpacing.sm),
            ) {
                if (logoRes != 0) {
                    Image(
                        painter = painterResource(logoRes),
                        contentDescription = "HUI Agent 图标",
                        modifier = Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)),
                    )
                } else {
                    HuiGlyph(HuiGlyphKey.Agent, Modifier.size(48.dp), tint = colors.primary)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
                    Text("HUI Agent", style = MaterialTheme.typography.headlineSmall, color = colors.onSurface)
                    Text("版本 $version · 闭源软件", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                        HuiBadge("本机运行", sem.success)
                        HuiBadge("模型无关", sem.readOnly)
                    }
                }
            }
        }

        // —— 这是什么 ——
        HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card) {
            Column(Modifier.padding(HuiSpacing.sm).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                Text("这是什么", style = MaterialTheme.typography.titleSmall)
                Text(
                    "HUI Agent 是一个完全独立的手机版 Codex —— 在 Android 设备内运行编码 Agent Loop、工作区、终端、Git、编辑器、Diff 审查、模型路由和权限适配。" +
                        "不依赖 Codex CLI、DSH 客户端、远程 IDE、云沙箱或桌面端转发。",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                )
            }
        }

        // —— 特性 ——
        HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card) {
            Column(Modifier.padding(HuiSpacing.sm).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                Text("主要能力", style = MaterialTheme.typography.titleSmall)
                val rows = listOf(
                    "Agent Loop · 25 步上限 · 工具调用超时 / 取消 / 确认门" to HuiGlyphKey.Agent,
                    "模型无关 · OpenAI / DeepSeek / Anthropic / Gemini / Ollama / llama.cpp / 本地 MNN" to HuiGlyphKey.Models,
                    "Shizuku 主执行 + 无障碍薄适配 · Root 仅作可选增强" to HuiGlyphKey.Shield,
                    "PRoot + Alpine/Debian rootfs · bash / git / python / node / ripgrep" to HuiGlyphKey.Terminal,
                    "Hindsight 记忆 · retain / recall / reflect · 本地 JSONL" to HuiGlyphKey.Steps,
                    "Orbit 自适应工作台 · 深浅主题、动态壁纸和减少动态效果" to HuiGlyphKey.Media,
                    "工作区沙箱 · 审计日志 · PrivacyGate 脱敏 · 密钥走 Android Keystore" to HuiGlyphKey.Diff,
                )
                for ((text, glyph) in rows) {
                    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                        HuiGlyph(glyph, Modifier.size(18.dp), tint = colors.primary)
                        Text(text, style = MaterialTheme.typography.bodySmall, color = colors.onSurface, modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        // —— 赞助 ——
        HuiNeuCard(
            Modifier.fillMaxWidth(),
            shape = HuiShapes.card,
            colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = colors.primaryContainer),
        ) {
            Column(
                Modifier.padding(HuiSpacing.sm).huiCardCurveWash(),
                verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HuiGlyph(HuiGlyphKey.Agent, Modifier.size(22.dp), tint = colors.onPrimaryContainer)
                    Spacer(Modifier.width(HuiSpacing.xs))
                    Text("赞助 HUI Agent", style = MaterialTheme.typography.titleMedium, color = colors.onPrimaryContainer)
                }
                Text(
                    "如果这个 Agent 帮到了你，欢迎到赞助页支持作者。两处入口内容相同，备用入口在主入口打不开时使用。",
                    style = MaterialTheme.typography.bodySmall, color = colors.onPrimaryContainer.copy(alpha = .82f),
                )
                SponsorLinkRow(
                    label = "主入口",
                    detail = "huijui123neo.github.io",
                    url = HuiSponsorLinks.MAIN,
                    onClick = { openExternal(context, HuiSponsorLinks.MAIN) },
                )
                SponsorLinkRow(
                    label = "备用入口",
                    detail = "huijui123neo.github.io/donate-site/",
                    url = HuiSponsorLinks.BACKUP,
                    onClick = { openExternal(context, HuiSponsorLinks.BACKUP) },
                )
            }
        }

        // —— 版权 / 闭源 ——
        HuiNeuCard(Modifier.fillMaxWidth(), shape = HuiShapes.card) {
            Column(Modifier.padding(HuiSpacing.sm).huiCardCurveWash(), verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                Text("版权与授权", style = MaterialTheme.typography.titleSmall)
                Text(
                    "HUI Agent $version · 版权所有 © HUIJUI-NEXT。本应用为闭源软件，源码不公开，不提供再分发授权。",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(HuiSpacing.lg))
    }
}

@Composable
private fun SponsorLinkRow(label: String, detail: String, url: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    HuiGlassSurface(
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "打开赞助$label $url" },
        cornerRadius = 20.dp,
        onClick = onClick,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = HuiSpacing.sm, vertical = HuiSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
        ) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                Text(detail, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant, maxLines = 1)
            }
            HuiGlyph(HuiGlyphKey.Chevron, Modifier.size(18.dp), tint = colors.primary)
        }
    }
}
