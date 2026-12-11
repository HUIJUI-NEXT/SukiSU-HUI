package com.sukisu.hui.ui.screen.home

import android.content.Context
import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sukisu.hui.R
import com.sukisu.hui.design.motion.HuiParticleStorm
import com.sukisu.hui.design.motion.HuiSkinTexture
import com.sukisu.hui.design.tokens.HuiRadius
import com.sukisu.hui.design.tokens.HuiSpacing
import com.sukisu.hui.rootx.ShizukuProbe

/**
 * Extracted parts of the home status card.
 *
 * Everything here renders a value the card already decided: the working mode, the container
 * colours and the Shizuku dispatch all stay in [HuiHomeScreen]. Only the probe is stateful, and
 * it is stateful in exactly one place so the re-probe keys ([LocalLifecycleOwner], the `probeTick`
 * in [LaunchedEffect]) cannot drift apart.
 */

/**
 * Shizuku probe that re-runs on every ON_RESUME.
 *
 * Keys are deliberately identical to the original inline version: `remember` with no key for the
 * result, `DisposableEffect(lifecycleOwner)` for the observer and `LaunchedEffect(probeTick)` for
 * the binder call, so a resume still re-probes and a recomposition still does not.
 */
@Composable
internal fun rememberShizukuProbe(context: Context): ShizukuProbe.Result? {
    val pm = remember(context) { context.packageManager }

    // Shizuku is the other way in: when it is authorized, the manager is working through it
    // rather than through the kernel, and that is what the card must say.
    var shizuku by remember { mutableStateOf<ShizukuProbe.Result?>(null) }
    var probeTick by remember { mutableIntStateOf(0) }
    // Re-probe whenever the screen comes back to the foreground: the Shizuku permission dialog is
    // an activity result, and the user also starts or stops the service from another app. Probing
    // only once on first composition would leave the card showing a stale state forever.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                // Binder IPC off the main thread; the LaunchedEffect below owns the coroutine.
                probeTick += 1
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(probeTick) {
        shizuku = runCatching { ShizukuProbe.probe(pm) }.getOrNull()
    }
    return shizuku
}

/** Headline row: what the card calls the current mode, plus the mode chip when there is one. */
@Composable
internal fun StatusHeadline(modeLabel: String?, kernelInstalled: Boolean, onContainer: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            // modeLabel 非空不代表内核已经在跑：内置模块匹配上时它也是“可装 xxx”。
            // 不区分这两件事，卡片就会同时显示“工作中”和“内核未安装”。
            text = stringResource(
                when {
                    !kernelInstalled && modeLabel != null -> R.string.home_bundled_ready
                    modeLabel != null -> R.string.home_working
                    else -> R.string.home_not_installed
                }
            ),
            style = MaterialTheme.typography.headlineSmall,
            color = onContainer,
        )
        Spacer(Modifier.size(HuiSpacing.s))
        if (modeLabel != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(HuiRadius.tag))
                    .background(MaterialTheme.colorScheme.primary)
                    .padding(horizontal = HuiSpacing.s, vertical = HuiSpacing.xxs),
            ) {
                Text(
                    text = modeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
    }
}

/** Card backdrop: the primary gradient when a mode is reported, the ambient field when not. */
/**
 * 卡片背景：有工作模式时用主色渐变，否则用粒子层。
 * [pointer] 是当前触点（粒子层据此在手指附近加亮），为 null 时按普通氛围绘制。
 */
@Composable
internal fun BoxScope.StatusBackdrop(active: Boolean, pointer: Offset? = null) {
    if (active) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = 0.10f),
                            Color.Transparent,
                            Color.White.copy(alpha = 0.04f),
                        ),
                    ),
                ),
        )
    } else {
        Box(Modifier.matchParentSize()) {
            HuiParticleStorm(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.matchParentSize(),
                particleCount = 1200,
                pointer = pointer,
            )
            // 皮肤质感叠在粒子之上：AURORA 流动极光，PAPER 纸纹，CLASSIC 不加层。
            HuiSkinTexture(
                modifier = Modifier.matchParentSize(),
                accent = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/**
 * Shizuku row: actionable. Installed-but-not-authorized is the state a user most often needs to
 * act on, so the row itself is the button. The tap targets are decided by the caller.
 */
@Composable
internal fun ShizukuNoticeRow(
    probe: ShizukuProbe.Result,
    authorized: Boolean,
    onContainer: Color,
    onTap: (ShizukuProbe.State) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(HuiRadius.button))
            .clickable { onTap(probe.state) }
            .padding(vertical = HuiSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
    ) {
        Box(
            Modifier
                .size(6.dp)
                .background(
                    when (authorized) {
                        true -> MaterialTheme.colorScheme.secondary
                        false -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    CircleShape,
                ),
        )
        Text(
            text = probe.label,
            style = MaterialTheme.typography.labelSmall,
            color = onContainer,
            modifier = Modifier.weight(1f),
        )
        if (!authorized) {
            Text(
                text = stringResource(R.string.home_go),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** Install call to action, shown when no working mode is reported, or when a bundled module fits. */
@Composable
internal fun InstallPrompt(onInstall: () -> Unit, label: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(HuiRadius.button))
            .background(MaterialTheme.colorScheme.primary)
            .clickable { onInstall() }
            .padding(horizontal = HuiSpacing.xl, vertical = HuiSpacing.s),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onPrimary,
        )
    }
}

/**
 * One-line explanation of the reported mode.
 *
 * Kept out of the composable so both branches of the card read the same `when`, and so the text
 * cannot drift between the kernel and Shizuku paths.
 */
internal fun statusSubtitle(
    resources: Resources,
    kernelInstalled: Boolean,
    ksuVersion: String?,
    kernelUapi: String?,
    managerUapi: String,
    shizukuAuthorized: Boolean,
    kernelSupported: Boolean,
): String = when {
    kernelInstalled -> resources.getString(
        R.string.home_status_kernel_versions,
        ksuVersion ?: "—",
        kernelUapi ?: managerUapi,
    )
    shizukuAuthorized -> resources.getString(R.string.home_status_shizuku)
    else -> resources.getString(
        if (kernelSupported) R.string.home_status_tap_install
        else R.string.home_status_unsupported
    )
}

/**
 * Tap targets for the Shizuku row, resolved against the probe state.
 *
 * Unauthorized opens Shizuku's own confirmation dialog; Stopped starts the Shizuku app so the
 * user can launch the service, since there is no API to start it for them.
 */
internal fun shizukuTapHandler(context: Context): (ShizukuProbe.State) -> Unit = { probeState ->
    when (probeState) {
        ShizukuProbe.State.Unauthorized ->
            ShizukuProbe.requestPermission()

        ShizukuProbe.State.Stopped ->
            runCatching {
                context.startActivity(
                    context.packageManager.getLaunchIntentForPackage(ShizukuProbe.PACKAGE),
                )
            }

        else -> Unit
    }
}