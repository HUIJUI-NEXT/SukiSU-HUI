package com.sukisu.hui.ui.screen.themestore

import com.sukisu.hui.design.tokens.HuiSpacing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.material.ExpressiveConfirmDialog
import com.sukisu.hui.ui.component.material.ExpressiveDialog
import com.sukisu.hui.ui.component.material.ExpressiveScaffold
import com.sukisu.hui.ui.component.material.TopBarBackButton
import com.sukisu.hui.ui.component.material.expressiveTopAppBarColors

@Composable
internal fun ThemeStoreConsentDialog(
    alreadyAccepted: Boolean,
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scrollState = rememberScrollState()
    ExpressiveDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.theme_store_consent_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 340.dp)
                    .verticalScroll(scrollState),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    stringResource(R.string.theme_store_consent_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.theme_store_consent_r18_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = if (alreadyAccepted) onDismiss else onAccept,
                shapes = ButtonDefaults.shapes(),
            ) {
                Text(
                    stringResource(
                        if (alreadyAccepted) R.string.theme_store_consent_close
                        else R.string.theme_store_consent_accept,
                    ),
                )
            }
        },
        dismissButton = if (alreadyAccepted) {
            null
        } else {
            {
                FilledTonalButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.theme_store_consent_decline))
                }
            }
        },
    )
}

@Composable
internal fun ThemeStorePreferencesScreen(
    consentAccepted: Boolean,
    showR18: Boolean,
    onToggleShowR18: (Boolean) -> Unit,
    onRequestConsent: () -> Unit,
    onRevokeConsent: () -> Unit,
    onBack: () -> Unit,
) {
    var showAgreement by remember { mutableStateOf(false) }
    var showRevokeConfirm by remember { mutableStateOf(false) }
    val pageContainer = MaterialTheme.colorScheme.surface

    ExpressiveScaffold(
        containerColor = pageContainer,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.theme_store_preferences)) },
                navigationIcon = { TopBarBackButton(onClick = onBack) },
                colors = expressiveTopAppBarColors(),
                windowInsets = WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                ),
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
        ),
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
        ) {
            PreferencesConsentCard(
                consentAccepted = consentAccepted,
                onRequestConsent = onRequestConsent,
                onShowRevoke = { showRevokeConfirm = true },
                onShowAgreement = { showAgreement = true },
            )
            PreferencesR18Card(
                consentAccepted = consentAccepted,
                showR18 = showR18,
                onToggleShowR18 = onToggleShowR18,
            )
        }
    }

    if (showAgreement) {
        ThemeStoreConsentDialog(
            alreadyAccepted = consentAccepted,
            onAccept = { showAgreement = false },
            onDismiss = { showAgreement = false },
        )
    }
    if (showRevokeConfirm) {
        ExpressiveConfirmDialog(
            title = stringResource(R.string.theme_store_consent_revoke_title),
            message = stringResource(R.string.theme_store_consent_revoke_message),
            confirmText = stringResource(R.string.theme_store_consent_revoke),
            dismissText = stringResource(R.string.cancel),
            onConfirm = {
                showRevokeConfirm = false
                onRevokeConsent()
            },
            onDismiss = { showRevokeConfirm = false },
        )
    }
}

@Composable
internal fun ThemeStoreConsentRequiredMaterial(
    onRequestConsent: () -> Unit,
    onOpenPreferences: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(R.string.theme_store_consent_required_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.size(4.dp))
        Text(
            stringResource(R.string.theme_store_consent_required_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.size(12.dp))
        Button(onClick = onRequestConsent, shapes = ButtonDefaults.shapes()) {
            Text(stringResource(R.string.theme_store_consent_accept))
        }
        FilledTonalButton(onClick = onOpenPreferences, shapes = ButtonDefaults.shapes()) {
            Text(stringResource(R.string.theme_store_preferences))
        }
    }
}
