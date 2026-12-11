package com.sukisu.hui.ui.screen.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.sukisu.hui.data.kernel.BundledKernels
import com.sukisu.hui.rootx.ShizukuProbe
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.sukisu.hui.ui.theme.backgroundAwareColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.design.component.HuiAnimatedLogo
import com.sukisu.hui.design.component.HuiGroupCard
import com.sukisu.hui.design.component.HuiGroupDivider
import com.sukisu.hui.design.component.HuiMeter
import com.sukisu.hui.design.motion.HuiBurstRipple
import com.sukisu.hui.design.motion.HuiTilt3D
import com.sukisu.hui.design.theme.HuiMotionLevel
import com.sukisu.hui.design.theme.LocalHuiMotionLevel
import com.sukisu.hui.design.tokens.HuiAlpha
import com.sukisu.hui.design.tokens.HuiRadius
import com.sukisu.hui.design.tokens.HuiSpacing

/**
 * HUI home screen.
 *
 * Keeps Nova's information order — status card, version/device rows, security rows, support
 * links — because that order is what people already know and it answers "is it installed"
 * first. What changes is only the surface: tokens from `designsystem`, a single entrance clock,
 * and a gauge instead of plain text where a value has a ceiling.
 *
 * The status card branches on the same condition Nova uses (`ksuVersion != null`). Getting this
 * wrong is what produced the earlier contradiction of "root 正常" next to "内核未连接": those two
 * are the same fact, and a screen that reports both is worse than one that reports neither.
 */
@Composable
fun HuiHomeScreen(
    state: HomeUiState,
    actions: HomeActions,
    bottomInnerPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val level = LocalHuiMotionLevel.current
    // Same signal Nova uses: ksuVersion is non-null exactly when the kernel side answered a
    // supercall with a version. Using anything else (a direct Natives call, or "root available")
    // produces the contradiction this screen had before: "root 正常" next to "内核未连接".
    val kernelInstalled = state.ksuVersion != null

    val clock = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (level == HuiMotionLevel.Off) {
            clock.snapTo(1f)
        } else {
            clock.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    // Was 820ms and still read as instant because every block started within the
                    // first half of it. The whole screen now assembles over 1.5s, with the last
                    // block finishing at the end instead of at 0.84.
                    durationMillis = if (level == HuiMotionLevel.Reduced) 500 else 1500,
                    easing = CubicBezierEasing(0.32f, 0f, 0.24f, 1f),
                ),
            )
        }
    }
    val t = clock.value
    fun phase(start: Float, end: Float): Float =
        ((t - start) / (end - start)).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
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
        // 每个 item 都带 key：状态卡会在 RootGrantedStatusCard 与 StatusBlock 之间切换，
        // 没有 key 时 LazyColumn 会把两者当成同一项复用，切换瞬间会闪一下并丢掉各自的动画。
        item(key = "header") {
            HomeHeader(state = state, kernelInstalled = kernelInstalled, progress = phase(0f, 0.26f))
        }

        // H123 助手放在首页第一屏的最上方：它是这个管理器唯一能“听懂人话”的入口，
        // 放在下面会被状态卡和统计卡挤到折叠线以下。
        item(key = "h123") {
            H123HeroCard(
                onOpen = actions.onOpenAi,
                kernelInstalled = kernelInstalled,
                progress = phase(0.04f, 0.30f),
            )
        }

        item(key = "status") {
            if (state.isRootAvailable && !kernelInstalled) {
                RootGrantedStatusCard(
                    directInstallAvailable = state.kernelVersion.isGKI(),
                    onInstall = actions.onInstallClick,
                )
            } else {
                StatusBlock(
                    state = state,
                    actions = actions,
                    kernelInstalled = kernelInstalled,
                    progress = phase(0.10f, 0.42f),
                )
            }
        }

        item(key = "dashboard") {
            HomeDashboardActions(state = state, actions = actions)
        }

        item(key = "gauges") {
            SecurityGauges(state = state, progress = phase(0.24f, 0.56f))
        }

        item(key = "info") {
            InfoBlock(
                rows = listOf(
                    stringResource(R.string.home_manager_version) to state.systemInfo.managerVersion,
                    stringResource(R.string.home_kernel) to state.systemInfo.kernelVersion,
                    stringResource(R.string.home_device_model) to state.systemInfo.deviceModel,
                    stringResource(R.string.home_fingerprint) to state.systemInfo.fingerprint,
                ),
                progress = phase(0.24f, 0.56f),
            )
        }
    }
    }
}

// ---------------------------------------------------------------- header

@Composable
private fun HomeHeader(
    state: HomeUiState,
    kernelInstalled: Boolean,
    progress: Float,
) {
    val level = LocalHuiMotionLevel.current
    val reduced = level != HuiMotionLevel.Full

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = HuiSpacing.s)
            .graphicsLayer {
                alpha = progress
                translationY = if (reduced) 0f else (1f - progress) * 12f * density
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.m),
    ) {
        Box(contentAlignment = Alignment.Center) {
            HuiBurstRipple(color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(78.dp))
            HuiAnimatedLogo(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                size = 56.dp,
                glowColor = MaterialTheme.colorScheme.primary,
                floatAmplitude = 1.5.dp,
                contentDescription = null,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = if (state.customHomeTitle.isNotBlank()) state.customHomeTitle
                else stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
            ) {
                Box(
                    Modifier
                        .size(6.dp)
                        .background(
                            if (kernelInstalled) MaterialTheme.colorScheme.secondary
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = HuiAlpha.secondary),
                            CircleShape,
                        ),
                )
                Text(
                    text = stringResource(
                        if (kernelInstalled) R.string.home_kernel_loaded
                        else R.string.home_kernel_missing
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- status

@Composable
private fun StatusBlock(
    state: HomeUiState,
    actions: HomeActions,
    kernelInstalled: Boolean,
    progress: Float,
) {
    val reduced = LocalHuiMotionLevel.current != HuiMotionLevel.Full
    val shape = RoundedCornerShape(HuiRadius.header)
    val context = LocalContext.current

    val probe = rememberShizukuProbe(context)
    val shizukuAuthorized = probe?.state == ShizukuProbe.State.Authorized

    // 没有内核、也没有 Shizuku 时，看看 APK 里有没有匹配本机的内置模块可装
    val bundled = remember(kernelInstalled, shizukuAuthorized) {
        if (kernelInstalled || shizukuAuthorized) null else BundledKernels.match(context)
    }

    // Working mode, in the order that matters to the user.
    val modeLabel = when {
        kernelInstalled -> (state.workingModeLabel.ifBlank { "LKM" }).uppercase()
        shizukuAuthorized -> "SHIZUKU"
        bundled != null -> stringResource(R.string.home_bundled_available, bundled.kmi)
        else -> null
    }

    val container = when {
        modeLabel != null -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f)
    }
    val onContainer = when {
        modeLabel != null -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val onShizukuTap = shizukuTapHandler(context)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = progress
                val s = if (reduced) 1f else 0.97f + 0.03f * progress
                scaleX = s
                scaleY = s
            },
    ) {
        HuiTilt3D(
            modifier = Modifier.fillMaxWidth(),
            maxTiltDegrees = 6f,
        ) { pointer ->
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = shape,
            color = backgroundAwareColor(container),
        ) {
            Box {
                StatusBackdrop(active = modeLabel != null, pointer = pointer)

                Column(Modifier.padding(HuiSpacing.xl)) {
                    StatusHeadline(
                        modeLabel = modeLabel,
                        kernelInstalled = kernelInstalled,
                        onContainer = onContainer,
                    )

                    Spacer(Modifier.height(HuiSpacing.xs))
                    Text(
                        text = statusSubtitle(
                            resources = LocalResources.current,
                            kernelInstalled = kernelInstalled,
                            ksuVersion = state.ksuVersion?.toString(),
                            kernelUapi = state.kernelUAPIVersion?.toString(),
                            managerUapi = state.managerUAPIVersion.toString(),
                            shizukuAuthorized = shizukuAuthorized,
                            kernelSupported = state.kernelVersion.isSupported(),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = onContainer.copy(alpha = 0.85f),
                    )

                    // Shizuku row: actionable. Installed-but-not-authorized is the state a user
                    // most often needs to act on, so the row itself is the button.
                    if (!kernelInstalled && probe != null && probe.state != ShizukuProbe.State.Absent) {
                        Spacer(Modifier.height(HuiSpacing.s))
                        ShizukuNoticeRow(
                            probe = probe,
                            authorized = shizukuAuthorized,
                            onContainer = onContainer,
                            onTap = onShizukuTap,
                        )
                    }

                    if (modeLabel == null || bundled != null) {
                        Spacer(Modifier.height(HuiSpacing.m))
                        // 内置模块匹配上时 modeLabel 是“可装 xxx”，原来这里不显示按钮，
                        // 用户看得见模块却点不进去；这时把 CTA 的文案也换掉。
                        InstallPrompt(
                            onInstall = { actions.onInstallClick() },
                            label = stringResource(
                                if (bundled != null) R.string.home_cta_install_bundled
                                else R.string.home_cta_install
                            ),
                        )
                    }
                }
            }
        }
        }
    }
}

// ---------------------------------------------------------------- info rows

@Composable
private fun InfoBlock(rows: List<Pair<String, String>>, progress: Float) {
    // 用 designsystem 的组卡片和分隔线，不再手写 Surface + 0.5dp 的 Box：
    // 之前那版的分隔线颜色和左边距跟设置页的列表对不上，同一个应用里两套分割线。
    HuiGroupCard(modifier = Modifier.graphicsLayer { alpha = progress }) {
        Column(Modifier.padding(vertical = HuiSpacing.xs)) {
            rows.forEachIndexed { index, (label, value) ->
                if (index > 0) {
                    HuiGroupDivider()
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HuiSpacing.l, vertical = HuiSpacing.m),
                    verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = value.ifBlank { "—" },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- gauges

@Composable
private fun SecurityGauges(state: HomeUiState, progress: Float) {
    // Read the raw string once. `Enforcing` is the only value that means enforced; anything else
    // (Permissive, Unknown) is not, and guessing from a substring made this disagree with the
    // text row that used to sit above it.
    val raw = state.systemInfo.selinuxStatus
    val enforcing = raw.equals("Enforcing", ignoreCase = true)
    val filtered = state.systemInfo.seccompStatus == 2 // SECCOMP_MODE_FILTER
    // stringResource 必须先取出来：ifBlank 的 lambda 不是 @Composable 上下文，
    // 把 stringResource 写在里面编译不过。
    val unknown = stringResource(R.string.home_unknown)

    androidx.compose.material3.Surface(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = progress },
        shape = RoundedCornerShape(HuiRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(HuiSpacing.xl)) {
            Gauge(
                label = "SELinux",
                value = raw.ifBlank { unknown },
                fraction = if (enforcing) 1f else 0.35f,
                ok = enforcing,
            )
            Spacer(Modifier.height(HuiSpacing.m))
            Gauge(
                label = "Seccomp",
                value = seccompLabel(state.systemInfo.seccompStatus),
                fraction = if (filtered) 1f else 0.35f,
                ok = filtered,
            )
        }
    }
}

@Composable
private fun Gauge(label: String, value: String, fraction: Float, ok: Boolean) {
    // The bar has to be visible against a light card, so an "ok" state uses the saturated
    // secondary seed rather than the container tint, and a bad state uses the error colour
    // instead of a fading tertiary. Previously both looked like a pale line.
    val accent = if (ok) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.error
    }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                color = accent,
            )
        }
        Spacer(Modifier.height(6.dp))
        HuiMeter(
            fraction = fraction,
            accent = accent,
            track = MaterialTheme.colorScheme.surfaceContainerHighest,
            height = 5.dp,
        )
    }
}

@Composable
private fun seccompLabel(status: Int): String = when (status) {
    2 -> stringResource(R.string.home_seccomp_filter)
    1 -> stringResource(R.string.home_seccomp_strict)
    else -> stringResource(R.string.home_seccomp_disabled)
}
