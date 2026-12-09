package com.sukisu.hui.ui.screen.themestore

import com.sukisu.hui.design.tokens.HuiSpacing
import com.sukisu.hui.design.tokens.HuiRadius
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R

/**
 * Read-only status labels of a source card: the endpoint table and the test/health result lines.
 * They render the sealed states declared in ThemeStoreSourcesScreen.kt and decide nothing.
 */

@Composable
private fun EndpointRowsMaterial(
    endpoints: SourceEndpoints?,
) {
    Surface(
        shape = RoundedCornerShape(HuiRadius.inner),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (endpoints == null) {
                Text(
                    text = stringResource(R.string.theme_store_source_invalid),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                EndpointRowMaterial(stringResource(R.string.theme_store_catalog_endpoint), endpoints.catalog)
                EndpointRowMaterial(stringResource(R.string.theme_store_themes_endpoint), endpoints.themes)
                EndpointRowMaterial(stringResource(R.string.theme_store_previews_endpoint), endpoints.previews)
                EndpointRowMaterial(stringResource(R.string.theme_store_avatars_endpoint), endpoints.avatars)
                EndpointRowMaterial(stringResource(R.string.theme_store_health_endpoint), endpoints.health)
                EndpointRowMaterial(stringResource(R.string.theme_store_token_header), endpoints.tokenHeader)
            }
        }
    }
}

@Composable
private fun EndpointRowMaterial(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun SourceTestTextMaterial(test: SourceTestState?) {
    when (test) {
        SourceTestState.Testing -> Text(
            text = stringResource(R.string.theme_store_source_testing),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        is SourceTestState.Success -> Text(
            text = when {
                test.cached -> stringResource(
                    R.string.theme_store_source_test_cache,
                    test.themes,
                )
                test.notModified -> stringResource(
                    R.string.theme_store_source_test_unchanged,
                    test.themes,
                )
                else -> stringResource(
                    R.string.theme_store_source_test_ok,
                    test.themes,
                )
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        is SourceTestState.Failure -> Text(
            text = stringResource(R.string.theme_store_source_test_failed) + " · " + test.message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        null -> Unit
    }
}

@Composable
private fun SourceHealthTextMaterial(health: SourceHealthState?) {
    when (health) {
        SourceHealthState.Checking -> Text(
            text = stringResource(R.string.theme_store_health_checking),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        is SourceHealthState.Success -> {
            val statusLabel = when {
                health.status.equals("ok", ignoreCase = true) ->
                    stringResource(R.string.theme_store_health_ok)
                health.status.equals("degraded", ignoreCase = true) ->
                    stringResource(R.string.theme_store_health_degraded)
                health.status.equals("down", ignoreCase = true) ->
                    stringResource(R.string.theme_store_health_down)
                else -> health.status.ifBlank {
                    stringResource(R.string.theme_store_health_unknown)
                }
            }
            val color = when {
                !health.ok -> MaterialTheme.colorScheme.error
                health.status.equals("degraded", ignoreCase = true) ->
                    MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.primary
            }
            Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs)) {
                Text(
                    text = "$statusLabel · ${health.latencyMs} ms",
                    style = MaterialTheme.typography.bodySmall,
                    color = color,
                )
                val details = mutableListOf<String>()
                if (health.themes != null) {
                    details += stringResource(
                        R.string.theme_store_health_details,
                        health.themes,
                        health.pending ?: 0,
                    )
                }
                if (health.databaseLatencyMs != null) {
                    details += stringResource(
                        R.string.theme_store_health_database,
                        health.databaseLatencyMs,
                    )
                }
                if (health.version != null) {
                    details += stringResource(
                        R.string.theme_store_health_version,
                        health.version,
                    )
                }
                if (details.isNotEmpty()) {
                    Text(
                        text = details.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        is SourceHealthState.Failure -> Text(
            text = stringResource(R.string.theme_store_health_failed) + " · " + health.message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        null -> Unit
    }
}
