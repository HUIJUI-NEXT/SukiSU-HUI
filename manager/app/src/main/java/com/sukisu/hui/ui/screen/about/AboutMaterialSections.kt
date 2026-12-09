package com.sukisu.hui.ui.screen.about

import com.sukisu.hui.design.tokens.HuiSpacing
import com.sukisu.hui.design.tokens.HuiRadius
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.material.SegmentedColumn
import com.sukisu.hui.ui.component.material.SegmentedListItem
import com.sukisu.hui.ui.component.material.SegmentedSwitchItem
import com.sukisu.hui.ui.component.material.TonalCard
import com.sukisu.hui.ui.screen.appicon.BuiltinAppIconPreview

/** Section bodies for [AboutScreenMaterial]; composition order lives in the screen file. */

@Composable
internal fun AboutHeroCard(state: AboutUiState) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 240.dp)
                .padding(24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(HuiRadius.button))
                    .background(Color.White)
            ) {
                BuiltinAppIconPreview(
                    icon = state.icon,
                    modifier = Modifier.fillMaxSize(),
                    foregroundOnly = true,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = state.appName,
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Black,
                )
                Text(
                    text = state.versionName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

@Composable
internal fun AboutPreferencesSection(
    state: AboutUiState,
    actions: AboutScreenActions,
    isKsuValid: Boolean,
) {
    SegmentedColumn(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        item {
            SegmentedSwitchItem(
                icon = Icons.Filled.SystemUpdate,
                title = stringResource(id = R.string.settings_check_update),
                summary = stringResource(id = R.string.settings_check_update_summary),
                checked = state.checkUpdate,
                onCheckedChange = actions.onSetCheckUpdate,
            )
        }
        item(visible = state.checkUpdate) {
            SegmentedSwitchItem(
                icon = Icons.Filled.Science,
                title = stringResource(id = R.string.settings_check_ci_update),
                summary = stringResource(id = R.string.settings_check_ci_update_summary),
                checked = state.checkCiUpdate,
                onCheckedChange = actions.onSetCheckCiUpdate,
            )
        }
        item(visible = isKsuValid) {
            SegmentedSwitchItem(
                icon = Icons.Filled.SystemUpdateAlt,
                title = stringResource(id = R.string.settings_module_check_update),
                summary = stringResource(id = R.string.settings_check_update_summary),
                checked = state.checkModuleUpdate,
                onCheckedChange = actions.onSetCheckModuleUpdate,
            )
        }
    }
}

@Composable
internal fun AboutLinksSection(
    state: AboutUiState,
    actions: AboutScreenActions,
) {
    SegmentedColumn(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        content = state.links.map { linkInfo ->
            {
                SegmentedListItem(
                    onClick = { actions.onOpenLink(linkInfo.url) },
                    headlineContent = { Text(linkInfo.fullText) }
                )
            }
        }
    )
}

@Composable
internal fun AboutContributorsSection(
    contributors: List<Contributor>,
    actions: AboutScreenActions,
) {
    Row(
        modifier = Modifier.padding(start = 28.dp, end = 28.dp, top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
    ) {
        Text(
            text = stringResource(R.string.about_contributors),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = contributors.size.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
    TonalCard(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
        ) {
            ContributorWall(
                contributors = contributors,
                onSelect = { actions.onOpenLink(it.profileUrl) },
            )
            Text(
                text = stringResource(R.string.about_contributors_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    TonalCard(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        ContributorNameWordmark(
            names = contributors.map { it.login },
            modifier = Modifier.padding(18.dp),
        )
    }
}
