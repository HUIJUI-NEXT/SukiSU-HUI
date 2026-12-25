package com.hui.agent.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.hui.agent.ui.components.OrbitSurface
import com.hui.agent.ui.components.orbitSurface
import com.hui.agent.ui.theme.HuiMotion
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.LocalReduceMotion
import com.hui.agent.ui.theme.LocalOrbitPalette
import com.hui.agent.ui.components.OrbitTone
import com.hui.agent.ui.components.OrbitEyebrow
import com.hui.agent.ui.components.OrbitBadge
import com.hui.agent.ui.components.OrbitTile

/** The activity owns insets. Show save/error feedback in view even far down a list. */
@Composable
internal fun PreferencePage(
    message: String?,
    onMessageShown: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        if (message != null) {
            snackbar.showSnackbar(message, withDismissAction = true, duration = SnackbarDuration.Short)
            onMessageShown()
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 720.dp).fillMaxSize().padding(horizontal = HuiSpacing.md),
            content = content,
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).widthIn(max = 600.dp))
    }
}

@Composable
internal fun PreferenceSearch(query: String, hint: String, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    val p = LocalOrbitPalette.current
    OutlinedTextField(
        value = query,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        shape = HuiShapes.card,
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = p.indigo) },
        placeholder = { Text(hint, style = MaterialTheme.typography.bodyMedium) },
        trailingIcon = if (query.isEmpty()) null else ({
            IconButton(onClick = { onChange(""); focus.clearFocus() }) {
                Icon(Icons.Outlined.Close, contentDescription = "清空搜索")
            }
        }),
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = p.raisedTop,
            focusedContainerColor = p.raisedTop,
            unfocusedBorderColor = p.hairline,
            focusedBorderColor = p.indigo,
            cursorColor = p.indigo,
            focusedTextColor = p.ink,
            unfocusedTextColor = p.ink,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
    )
}

@Composable
internal fun PreferenceLabel(title: String) {
    val p = LocalOrbitPalette.current
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.size(4.dp).clip(androidx.compose.foundation.shape.CircleShape).background(p.indigo))
        Text(title, style = MaterialTheme.typography.labelMedium, color = p.indigoOnSoft, modifier = Modifier.semantics { heading() })
    }
}

@Composable
internal fun PreferenceHint(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun PreferenceGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().orbitSurface(OrbitSurface.Raised, 20.dp)) {
        Column(content = content)
    }
}

@Composable
internal fun PreferenceLink(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val p = LocalOrbitPalette.current
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = HuiSpacing.md, vertical = HuiSpacing.sm),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp).clip(HuiShapes.badge).background(p.softTop), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = p.indigo)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = p.ink)
            PreferenceHint(subtitle)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun PreferenceSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = HuiSpacing.md, vertical = HuiSpacing.sm),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            PreferenceHint(subtitle)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** The two surfaces edit the same flags. Offline-only takes precedence over network permission. */
@Composable
internal fun NetworkPreferences(
    networkEnabled: Boolean, offlineOnly: Boolean,
    setNetworkEnabled: (Boolean) -> Unit, setOfflineOnly: (Boolean) -> Unit,
) {
    PreferenceSwitch("允许联网", "关闭后，模型推理仅使用本地或离线目标。", networkEnabled, setNetworkEnabled)
    PreferenceSwitch("仅使用离线模型", "即使允许联网，也不选择在线模型。", offlineOnly, setOfflineOnly)
}

@Composable
internal fun PreferenceDetails(visible: Boolean, content: @Composable () -> Unit) {
    if (LocalReduceMotion.current) {
        if (visible) content()
    } else {
        AnimatedVisibility(
            visible = visible,
            enter = expandVertically(tween(HuiMotion.ExpandMs, easing = HuiMotion.Standard), expandFrom = Alignment.Top) + fadeIn(tween(HuiMotion.FadeMs)),
            exit = shrinkVertically(tween(HuiMotion.FadeMs, easing = HuiMotion.Exit), shrinkTowards = Alignment.Top) + fadeOut(tween(HuiMotion.ItemFadeOutMs)),
        ) { content() }
    }
}
