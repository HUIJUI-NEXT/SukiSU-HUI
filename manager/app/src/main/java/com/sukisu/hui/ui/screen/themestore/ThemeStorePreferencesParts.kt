package com.sukisu.hui.ui.screen.themestore

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.material.ExpressiveSwitch

/**
 * Cards of the preferences screen. Both take their decisions from
 * [ThemeStorePreferencesScreen], so the visible state is always the state the screen holds.
 */

@Composable
internal fun PreferencesConsentCard(
    consentAccepted: Boolean,
    onRequestConsent: () -> Unit,
    onShowRevoke: () -> Unit,
    onShowAgreement: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
        ) {
            Text(
                stringResource(R.string.theme_store_consent_section),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(
                    if (consentAccepted) {
                        R.string.theme_store_consent_status_accepted
                    } else {
                        R.string.theme_store_consent_status_revoked
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = if (consentAccepted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
            Text(
                stringResource(
                    if (consentAccepted) {
                        R.string.theme_store_consent_connected_hint
                    } else {
                        R.string.theme_store_consent_revoked_hint
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.s)) {
                if (consentAccepted) {
                    FilledTonalButton(
                        onClick = onShowRevoke,
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.theme_store_consent_revoke))
                    }
                } else {
                    Button(
                        onClick = onRequestConsent,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.theme_store_consent_reagree))
                    }
                }
                FilledTonalButton(
                    onClick = onShowAgreement,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.theme_store_consent_view))
                }
            }
        }
    }
}

@Composable
internal fun PreferencesR18Card(
    consentAccepted: Boolean,
    showR18: Boolean,
    onToggleShowR18: (Boolean) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.theme_store_show_r18),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.size(4.dp))
                    Text(
                        stringResource(R.string.theme_store_show_r18_summary),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ExpressiveSwitch(
                    checked = showR18,
                    onCheckedChange = onToggleShowR18,
                    enabled = consentAccepted,
                )
            }
            Text(
                stringResource(
                    if (consentAccepted) {
                        R.string.theme_store_show_r18_sync_hint
                    } else {
                        R.string.theme_store_show_r18_need_consent
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = if (consentAccepted) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        }
    }
}
