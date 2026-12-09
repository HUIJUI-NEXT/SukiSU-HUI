package com.sukisu.hui.ui.screen.lsposed

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sukisu.hui.data.lsposed.LsposedRepository
import com.sukisu.hui.design.component.HuiCard
import com.sukisu.hui.design.component.HuiCardVariant
import com.sukisu.hui.design.tokens.HuiRadius
import com.sukisu.hui.design.tokens.HuiSpacing
import kotlinx.coroutines.launch

/**
 * LSPosed 状态页。
 *
 * 只读：显示是否安装、是否已注入、有哪些模块与其作用域数量，并提供打开 LSPosed
 * 管理器本身的入口。模块的启用与作用域修改仍然回到 LSPosed 管理器里做——
 * 它对这套配置有自己的事务与重启语义，绕过它写文件会在下次启动被覆盖。
 */
@Composable
fun LsposedScreen(bottomInnerPadding: Dp = 0.dp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf(LsposedRepository.Status()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        status = LsposedRepository.load(context)
        loading = false
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = HuiSpacing.page,
            end = HuiSpacing.page,
            top = HuiSpacing.s,
            bottom = bottomInnerPadding + HuiSpacing.xxl,
        ),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
    ) {
        item {
            HuiCard(
                title = "LSPosed",
                subtitle = status.error ?: when {
                    !status.managerInstalled && !status.daemonPresent -> "未安装 LSPosed"
                    status.active -> "已注入 · ${status.enabledCount}/${status.moduleCount} 个模块启用"
                    else -> "已安装但未检测到注入"
                },
                variant = HuiCardVariant.Raised,
                onClick = {
                    if (!loading) {
                        loading = true
                        scope.launch {
                            status = LsposedRepository.load(context)
                            loading = false
                        }
                    }
                },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.l)) {
                        Metric("模块", status.moduleCount.toString())
                        Metric("启用", status.enabledCount.toString())
                        Metric("作用域", status.scopeTotal.toString())
                    }
                    if (status.managerVersion.isNotBlank()) {
                        Text(
                            text = "管理器版本 " + status.managerVersion,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // 内置 hook 模块的实际状态：只有系统框架里真挂上了才算“已生效”。
                    Text(
                        text = when {
                            status.hookActive -> "内置模块已生效 · 已观察 " + status.hookLaunches + " 次应用启动" +
                                if (status.secureElementActive) " · 安全服务已挂钩" else ""
                            status.hookState["framework"] == "failed" ->
                                "内置模块挂钩失败：" + status.hookState["framework_error"].orEmpty()
                            else -> "内置模块未生效：在 LSPosed 里启用 HUI 并勾选系统框架与安全服务"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (status.hookActive) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s)) {
                        TextButton(
                            enabled = status.managerInstalled,
                            onClick = {
                                val intent = context.packageManager
                                    .getLaunchIntentForPackage(LsposedRepository.MANAGER_PACKAGE)
                                if (intent != null) {
                                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    runCatching { context.startActivity(intent) }
                                }
                            },
                        ) { Text("打开 LSPosed") }
                        TextButton(onClick = {
                            loading = true
                            scope.launch {
                                status = LsposedRepository.load(context)
                                loading = false
                            }
                        }) { Text(if (loading) "读取中…" else "刷新") }
                    }
                }
            }
        }

        if (status.modules.isEmpty() && !loading) {
            item {
                Text(
                    text = "没有检测到已安装的 LSPosed 模块。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(HuiSpacing.l),
                )
            }
        }

        items(status.modules, key = { it.packageName }) { module ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(HuiRadius.card),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(Modifier.padding(HuiSpacing.l)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = module.label,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = module.packageName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = when {
                                !module.enabled -> "已停用"
                                module.scopeCount == 0 -> "未设作用域"
                                else -> module.scopeCount.toString() + " 个作用域"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (module.enabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }

                    // 关键作用域：系统框架与安全服务是隐藏类模块最常缺的两项，
                    // 单独列出来比一句“作用域不足”有用。
                    val missing = LsposedRepository.RECOMMENDED_SCOPES
                        .filter { (pkg, _) -> !module.covers(pkg) }
                    if (module.enabled && missing.isNotEmpty()) {
                        Spacer(Modifier.height(HuiSpacing.s))
                        Text(
                            text = "建议补充：" + missing.take(3).joinToString("、") { it.second },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                        TextButton(
                            onClick = {
                                val text = missing.joinToString("\n") { (pkg, name) -> pkg + "  (" + name + ")" }
                                val clipboard = context.getSystemService(
                                    android.content.Context.CLIPBOARD_SERVICE,
                                ) as android.content.ClipboardManager
                                clipboard.setPrimaryClip(
                                    android.content.ClipData.newPlainText("scopes", text),
                                )
                            },
                        ) { Text("复制待补作用域") }
                    } else if (module.enabled && module.scopeCount > 0) {
                        Spacer(Modifier.height(HuiSpacing.xs))
                        Text(
                            text = "已覆盖系统框架与安全服务",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Column {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
