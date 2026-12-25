package com.hui.agent.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hui.agent.ui.theme.HuiSpacing
import com.hui.agent.ui.theme.HuiShapes

/** Let the supporting line use the full width, including beneath the trailing actions. */
@Composable
fun HuiScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    backLabel: String = "返回",
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val large = LocalDensity.current.fontScale >= 1.4f
    Column(modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = HuiSpacing.target), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                FilledTonalIconButton(onClick = onBack, shape = HuiShapes.card) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, backLabel) }
                Spacer(Modifier.width(HuiSpacing.xs))
            }
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            if (!large) Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
        }
        if (large) Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
