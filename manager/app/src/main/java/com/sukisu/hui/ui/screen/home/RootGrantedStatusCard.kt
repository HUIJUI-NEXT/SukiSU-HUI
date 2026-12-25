package com.sukisu.hui.ui.screen.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.design.tokens.HuiSpacing
import com.sukisu.hui.ui.LocalUiMode
import com.sukisu.hui.ui.UiMode
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun RootGrantedStatusCard(directInstallAvailable: Boolean, onInstall: () -> Unit) {
    val accent = if (LocalUiMode.current == UiMode.Miuix) {
        MiuixTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.primary
    }
    HomeCardSurface(
        onClick = onInstall,
        tone = HomeCardTone.Secondary,
        modifier = Modifier.fillMaxWidth(),
        contentDescription = stringResource(R.string.hui_home_kernel_missing),
    ) {
        Column(Modifier.padding(HuiSpacing.xl), verticalArrangement = Arrangement.spacedBy(HuiSpacing.m)) {
            Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Security, null, Modifier.size(20.dp), tint = accent)
                Text(stringResource(R.string.hui_home_root_granted), style = MaterialTheme.typography.labelLarge, color = accent)
            }
            Text(stringResource(R.string.hui_home_kernel_missing), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(if (directInstallAvailable) R.string.hui_home_direct_hint else R.string.hui_home_install_hint),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.install), style = MaterialTheme.typography.labelLarge, color = accent)
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(18.dp), tint = accent)
            }
        }
    }
}
