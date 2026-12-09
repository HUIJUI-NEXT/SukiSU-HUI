package com.sukisu.hui.ui.screen.builtinzygisk

import com.sukisu.hui.design.tokens.HuiRadius
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.Module
import com.sukisu.hui.ui.component.miuix.AppCard
import com.sukisu.hui.ui.util.BlurredBar
import com.sukisu.hui.ui.util.BuiltinZygiskConfig
import com.sukisu.hui.ui.util.BuiltinZygiskStatus
import com.sukisu.hui.ui.util.CustomTextKey
import com.sukisu.hui.ui.util.InjectedZygiskModule
import com.sukisu.hui.ui.util.customText
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TopAppBar as MiuixTopAppBar
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back as MiuixBack
import top.yukonga.miuix.kmp.icon.extended.Refresh as MiuixRefresh
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles

/**
 * Miuix sections of the built-in Zygisk dashboard.
 *
 * One renderer per file: BuiltinZygiskPartsMaterial is the twin of this file, and the two are kept
 * in step section by section. Only the status text helper is shared between them.
 */

@Composable
internal fun BuiltinZygiskStatusCardMiuix(
    uiState: BuiltinZygiskUiState,
    onRefresh: () -> Unit,
    onToggleInjected: (String) -> Unit,
    onToggleGroup: () -> Unit,
) {
    AppCard(
        modifier = Modifier.fillMaxWidth()
    ) {
        ZygiskStatusHeaderMiuix(onRefresh = onRefresh)
        HorizontalDivider()
        ZygiskStatusRowsMiuix(uiState.status)

        if (uiState.injectedModules.isEmpty()) {
            HorizontalDivider()
            ZygiskInjectedEmptyMiuix()
        }

        if (uiState.injectedModules.isNotEmpty()) {
            HorizontalDivider()
            GroupRowMiuix(
                title = stringResource(
                    R.string.builtin_zygisk_injected_group,
                    uiState.injectedModules.size
                ),
                expanded = uiState.injectedGroupExpanded,
                onClick = onToggleGroup,
            )
            if (uiState.injectedGroupExpanded) {
                ZygiskInjectedRowsMiuix(
                    modules = uiState.injectedModules,
                    expandedId = uiState.expandedInjectedId,
                    onToggleInjected = onToggleInjected,
                )
            }
        }
    }
}

@Composable
private fun ZygiskStatusHeaderMiuix(onRefresh: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MiuixText(
            text = stringResource(R.string.builtin_zygisk_status_title),
            style = textStyles.title4,
            color = colorScheme.primary,
            modifier = Modifier.weight(1f)
        )
        MiuixIconButton(onClick = onRefresh) {
            MiuixIcon(
                imageVector = MiuixIcons.MiuixRefresh,
                contentDescription = null,
                tint = colorScheme.onBackground,
            )
        }
    }
}

@Composable
private fun ZygiskStatusRowsMiuix(status: BuiltinZygiskStatus) {
    BasicComponent(
        title = stringResource(R.string.builtin_zygisk_monitor_status),
        summary = status.monitor?.label
            ?: stringResource(R.string.builtin_zygisk_status_stopped),
        endActions = {
            StatusChipMiuix(
                text = stringResource(
                    if (status.monitorRunning) {
                        R.string.builtin_zygisk_status_running
                    } else {
                        R.string.builtin_zygisk_status_stopped
                    }
                ),
                ok = status.monitorRunning
            )
        }
    )

    // One row per zygote ABI: which zygotes actually carry the loader.
    status.zygotes.forEach { zygote ->
        HorizontalDivider()
        BasicComponent(
            title = stringResource(R.string.builtin_zygisk_zygote_status, zygote.abi),
            endActions = {
                StatusChipMiuix(
                    text = stringResource(zygoteStateText(zygote.status)),
                    ok = zygote.status == "injected"
                )
            }
        )
    }

    HorizontalDivider()
    BasicComponent(
        title = stringResource(R.string.builtin_zygisk_daemon_status),
        summary = status.daemons
            .takeIf { it.isNotEmpty() }
            ?.joinToString("\n") { it.label }
            ?: stringResource(R.string.builtin_zygisk_status_stopped),
        endActions = {
            StatusChipMiuix(
                text = stringResource(
                    if (status.daemonRunning) {
                        R.string.builtin_zygisk_status_running
                    } else {
                        R.string.builtin_zygisk_status_stopped
                    }
                ),
                ok = status.daemonRunning
            )
        }
    )
}

@Composable
private fun ZygiskInjectedEmptyMiuix() {
    BasicComponent(
        title = stringResource(R.string.builtin_zygisk_injected_empty)
    )
}

@Composable
private fun ZygiskInjectedRowsMiuix(
    modules: List<InjectedZygiskModule>,
    expandedId: String?,
    onToggleInjected: (String) -> Unit,
) {
    modules.forEach { module ->
        val isNext = module.type == "next"
        val isExpanded = isNext && expandedId == module.id
        HorizontalDivider()
        ZygiskInjectedModuleRowMiuix(
            module = module,
            isNext = isNext,
            isExpanded = isExpanded,
            onToggleInjected = onToggleInjected,
        )
        if (isExpanded) {
            if (module.processes.isEmpty()) {
                HorizontalDivider()
                BasicComponent(
                    title = stringResource(R.string.builtin_zygisk_no_processes),
                    modifier = Modifier.padding(start = 16.dp)
                )
            } else {
                module.processes.forEach { process ->
                    HorizontalDivider()
                    BasicComponent(
                        title = process.name,
                        modifier = Modifier.padding(start = 16.dp),
                        endActions = {
                            PidTagMiuix(process.pid)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ZygiskInjectedModuleRowMiuix(
    module: InjectedZygiskModule,
    isNext: Boolean,
    isExpanded: Boolean,
    onToggleInjected: (String) -> Unit,
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        label = "moduleChevron"
    )
    BasicComponent(
        title = module.name,
        summary = buildString {
            append(zygiskModuleSummary(module))
            if (module.targets.isNotEmpty()) {
                append("\n").append(
                    stringResource(
                        R.string.builtin_zygisk_targets,
                        module.targets.joinToString(", ")
                    )
                )
            }
        },
        onClick = if (isNext) {
            { onToggleInjected(module.id) }
        } else {
            null
        },
        endActions = {
            if (isNext && module.processes.isNotEmpty()) {
                ZygiskBadgeMiuix(
                    stringResource(
                        R.string.builtin_zygisk_process_count,
                        module.processes.size
                    ),
                    primary = true
                )
                Spacer(Modifier.width(6.dp))
            }
            module.abi.forEach { abi ->
                ZygiskBadgeMiuix(abi, primary = false)
                Spacer(Modifier.width(4.dp))
            }
            if (isNext) {
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.rotate(chevronRotation)
                )
            }
        }
    )
}

@Composable
internal fun BuiltinZygiskOptionsSectionMiuix(
    config: BuiltinZygiskConfig,
    onSetOption: (String, String) -> Unit,
) {
    MiuixText(
        text = stringResource(R.string.builtin_zygisk_options_title),
        style = textStyles.title4,
        color = colorScheme.primary,
        modifier = Modifier.padding(start = 12.dp, bottom = 4.dp)
    )
    MiuixText(
        text = stringResource(R.string.builtin_zygisk_options_hint),
        style = textStyles.footnote1,
        color = colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(start = 12.dp, bottom = 8.dp)
    )

    AppCard(
        modifier = Modifier.fillMaxWidth()
    ) {
        SwitchPreference(
            title = stringResource(R.string.builtin_zygisk_opt_anonymous_memory),
            summary = stringResource(R.string.builtin_zygisk_opt_anonymous_memory_summary),
            checked = config.anonymousMemory,
            onCheckedChange = { onSetOption("anonymous_memory", if (it) "1" else "0") }
        )
        SwitchPreference(
            title = stringResource(R.string.builtin_zygisk_opt_custom_linker),
            summary = stringResource(R.string.builtin_zygisk_opt_custom_linker_summary),
            checked = config.customLinker,
            onCheckedChange = { onSetOption("custom_linker", if (it) "1" else "0") }
        )
        SwitchPreference(
            title = stringResource(R.string.builtin_zygisk_opt_lsplt),
            summary = stringResource(R.string.builtin_zygisk_opt_lsplt_summary),
            checked = config.pltEngine == "lsplt",
            onCheckedChange = { onSetOption("plt_engine", if (it) "lsplt" else "bytehook") }
        )
    }
}

@Composable
internal fun BuiltinZygiskModulesHeadingMiuix() {
    MiuixText(
        text = stringResource(R.string.builtin_zygisk_modules_title),
        style = textStyles.title4,
        color = colorScheme.primary,
        modifier = Modifier.padding(start = 12.dp, bottom = 4.dp)
    )
    MiuixText(
        text = stringResource(R.string.builtin_zygisk_impl_hint),
        style = textStyles.footnote1,
        color = colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(start = 12.dp, bottom = 8.dp)
    )
}

@Composable
internal fun BuiltinZygiskEmptyModulesMiuix() {
    AppCard(
        modifier = Modifier.fillMaxWidth()
    ) {
        MiuixText(
            text = stringResource(R.string.builtin_zygisk_no_modules),
            style = textStyles.body2,
            color = colorScheme.onBackground.copy(alpha = 0.75f),
            modifier = Modifier.padding(24.dp)
        )
    }
}

@Composable
internal fun BuiltinZygiskModuleListMiuix(
    uiState: BuiltinZygiskUiState,
    onSwitch: (String, String) -> Unit,
) {
    AppCard(
        modifier = Modifier.fillMaxWidth()
    ) {
        val providers = uiState.implementation.providers
        val currentId = uiState.implementation.id
        uiState.zygiskModules.forEachIndexed { index, module ->
            val isProvider = providers.contains(module.id)
            val isCurrent = module.id == currentId &&
                uiState.implementation.state == "running"
            if (index > 0) HorizontalDivider()
            ZygiskModuleRowMiuix(
                module = module,
                isSwitchable = isProvider && !isCurrent,
                isCurrent = isCurrent,
                onSwitch = { onSwitch(module.id, module.name) },
            )
        }
    }
}

@Composable
private fun ZygiskModuleRowMiuix(
    module: Module,
    isSwitchable: Boolean,
    isCurrent: Boolean,
    onSwitch: () -> Unit,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val errorColor = MaterialTheme.colorScheme.error
    val moduleSummary = buildString {
        append("${module.version} (${module.author})\n")
        if (module.suppressedByBuiltin) {
            append(stringResource(R.string.builtin_zygisk_suppressed_hint))
        } else if (module.description.isNotEmpty()) {
            append(module.description)
        }
    }.trimEnd()
    val isSuppressed = module.suppressedByBuiltin
    val suppressedTag = stringResource(R.string.module_suppressed_by_builtin)
    val errorContainerColor = MaterialTheme.colorScheme.errorContainer
    val onErrorContainerColor = MaterialTheme.colorScheme.onErrorContainer

    BasicComponent(
        title = module.name,
        summary = moduleSummary,
        onClick = if (isSwitchable) onSwitch else null,
        startAction = {
            Icon(
                imageVector = Icons.Rounded.Extension,
                contentDescription = null,
                tint = if (isSuppressed) errorColor else primaryColor,
                modifier = Modifier.padding(end = 12.dp)
            )
        },
        endActions = {
            if (isSuppressed) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(errorContainerColor)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    MiuixText(
                        text = suppressedTag,
                        style = textStyles.body2,
                        color = onErrorContainerColor
                    )
                }
            }
            if (isCurrent) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = primaryColor
                )
            }
        }
    )
}

/// A small label for the module API and its ABIs, matching the Material rows.
@Composable
private fun ZygiskBadgeMiuix(text: String, primary: Boolean) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(HuiRadius.tag))
            .background(if (primary) colors.secondaryContainer else colors.surfaceVariant)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        MiuixText(
            text = text,
            style = textStyles.body2,
            color = if (primary) colors.onSecondaryContainer else colors.onSurfaceVariant
        )
    }
}

/// The tag carrying a process id: Miuix labels are rounded rectangles, not pills.
@Composable
private fun PidTagMiuix(pid: Int) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(HuiRadius.tag))
            .background(colorScheme.surfaceContainerHigh)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        MiuixText(
            text = "PID $pid",
            style = textStyles.footnote1,
            color = colorScheme.onSurfaceVariantSummary
        )
    }
}

/// A collapsible group of served modules inside the status card.
@Composable
private fun GroupRowMiuix(title: String, expanded: Boolean, onClick: () -> Unit) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "groupChevron"
    )
    BasicComponent(
        title = title,
        onClick = onClick,
        endActions = {
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.rotate(rotation)
            )
        }
    )
}

/// The rounded state chip of the live rows.
@Composable
private fun StatusChipMiuix(text: String, ok: Boolean) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (ok) colors.primaryContainer else colors.errorContainer)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        MiuixText(
            text = text,
            style = textStyles.body2,
            color = if (ok) colors.onPrimaryContainer else colors.onErrorContainer
        )
    }
}

/// The Miuix top bar of the dashboard: blur-aware background, RTL-aware back chevron.
@Composable
internal fun BuiltinZygiskTopBarMiuix(
    onBack: () -> Unit,
    scrollBehavior: ScrollBehavior,
    barColor: Color,
    backdrop: LayerBackdrop?,
) {
    BlurredBar(backdrop) {
        MiuixTopAppBar(
            title = customText(CustomTextKey.ZYGISK_DASHBOARD_TITLE),
            color = barColor,
            navigationIcon = {
                MiuixIconButton(onClick = onBack) {
                    val layoutDirection = LocalLayoutDirection.current
                    MiuixIcon(
                        modifier = Modifier.graphicsLayer {
                            if (layoutDirection == LayoutDirection.Rtl) scaleX = -1f
                        },
                        imageVector = MiuixIcons.MiuixBack,
                        contentDescription = null,
                        tint = colorScheme.onBackground,
                    )
                }
            },
            scrollBehavior = scrollBehavior,
        )
    }
}
