package com.sukisu.hui.ui.screen.rootx

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.sukisu.hui.R
import com.sukisu.hui.design.component.HuiHeaderMetric
import com.sukisu.hui.design.component.HuiScreenTitle
import com.sukisu.hui.design.component.HuiStatusHeader
import com.sukisu.hui.design.component.HuiStatusTone
import com.sukisu.hui.design.component.huiGridEntrance
import com.sukisu.hui.design.tokens.HuiSpacing
import com.sukisu.hui.rootx.OneClickRoot
import com.sukisu.hui.rootx.RootProbe
import com.sukisu.hui.rootx.RootProbeReport
import kotlinx.coroutines.launch

/**
 * Root capability screen.
 *
 * This file is deliberately an orchestrator only: state plus layout order. Everything that
 * renders lives in [RootSections]; everything that decides lives in `rootx/`. That split is what
 * keeps the composable under the size budget instead of drifting back to 250 lines.
 */
@Composable
fun RootAcquisitionScreen(modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val controller = remember { OneClickRoot() }

    var report by remember { mutableStateOf<RootProbeReport?>(null) }
    var result by remember { mutableStateOf<OneClickRoot.Result?>(null) }
    var busy by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        report = runCatching { RootProbe.run() }.getOrNull()
        busy = false
    }

    Column(modifier = modifier.fillMaxSize()) {
        HuiScreenTitle(text = stringResource(R.string.hui_rootx_title))

        LazyColumn(
            contentPadding = PaddingValues(
                start = HuiSpacing.page,
                end = HuiSpacing.page,
                bottom = HuiSpacing.xxl,
            ),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
        ) {
            item {
                RootStatusHeader(
                    report = report,
                    busy = busy,
                    rooted = result?.rooted == true,
                )
            }

            // Gate on the shared detector, not on the probe report: a device with root from a
            // foreign manager reports channel != "ksu", but so does a device with no root at all,
            // and only the former gets the read-only notice.
            item {
                RootSourceBanner()
            }

            item {
                CapabilityCenterSection(Modifier.huiGridEntrance(0))
            }

            item {
                RootActionRow(
                    busy = busy,
                    hasResult = result != null,
                    onAcquire = {
                        busy = true
                        scope.launch {
                            result = runCatching { controller.acquire() }.getOrNull()
                            report = result?.report ?: report
                            busy = false
                        }
                    },
                    onProbe = {
                        busy = true
                        scope.launch {
                            report = runCatching { RootProbe.run() }.getOrNull()
                            busy = false
                        }
                    },
                )
            }

            val snapshot = report
            if (snapshot == null) {
                item { RootLoadingSkeleton() }
            } else {
                item { RootMetricTiles(snapshot, Modifier.huiGridEntrance(0)) }
                item { TempRootSection(snapshot, Modifier.huiGridEntrance(1)) }
                item { BootChainSection(snapshot, Modifier.huiGridEntrance(2)) }
                item { PlanChainSection(snapshot, Modifier.huiGridEntrance(3)) }
            }

            val executed = result
            if (executed != null) {
                item {
                    ResultSection(executed, Modifier.huiGridEntrance(4))
                }
            }

            item {
                RootDoctorSection(Modifier.huiGridEntrance(5))
            }
        }
    }
}

/**
 * Header that swaps between the skeleton, the live report, and a "rooted" state.
 *
 * The swap goes through [HuiStatusHeader]'s own content rather than AnimatedContent, because the
 * header keeps a fixed height — animating its size would shift everything below it.
 */
@Composable
private fun RootStatusHeader(
    report: RootProbeReport?,
    busy: Boolean,
    rooted: Boolean,
) {
    HuiStatusHeader(
        title = report?.model ?: stringResource(R.string.hui_rootx_probing),
        subtitle = when {
            report == null -> stringResource(R.string.hui_rootx_probing_sub)
            report.channel == "none" -> stringResource(R.string.hui_rootx_no_channel)
            else -> stringResource(
                R.string.hui_rootx_channel_line,
                report.channel.uppercase(),
                report.kernelRelease,
            )
        },
        statusText = when {
            busy -> stringResource(R.string.hui_rootx_status_busy)
            rooted -> stringResource(R.string.hui_rootx_status_rooted)
            report == null -> stringResource(R.string.hui_rootx_probing)
            else -> report.tempRootTier.name
        },
        statusTone = when {
            busy -> HuiStatusTone.Pending
            rooted -> HuiStatusTone.Granted
            report == null -> HuiStatusTone.Info
            else -> HuiStatusTone.Inactive
        },
        metrics = listOf(
            HuiHeaderMetric(
                "Android",
                "${report?.androidRelease ?: "—"} (${report?.sdk ?: 0})",
            ),
            HuiHeaderMetric("UAPI", report?.uapiVersion?.toString() ?: "—"),
            HuiHeaderMetric("Patch", report?.securityPatch ?: "—"),
        ),
    )
}
