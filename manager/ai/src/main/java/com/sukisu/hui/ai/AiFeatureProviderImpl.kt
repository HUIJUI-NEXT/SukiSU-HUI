package com.sukisu.hui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sukisu.hui.ai.api.AiFeatureProvider
import com.sukisu.hui.ai.api.AiHost
import com.sukisu.hui.ai.api.AiNavigationTarget

/**
 * Loaded by name through `AiFeatureBridge`, so the host never links against this
 * module at compile time. Registering here is all it takes for the manager's AI
 * entries to appear; removing the module removes them again.
 *
 * The interface returns composable lambdas, so the overrides themselves are plain
 * functions — only the returned lambda carries the composition context.
 */
class AiFeatureProviderImpl : AiFeatureProvider {

    private var host: AiHost? = null

    override fun install(host: AiHost) {
        this.host = host
    }

    override fun chatScreen(
        onClose: () -> Unit,
        onOpenSettings: () -> Unit,
        onNavigate: (AiNavigationTarget) -> Unit,
    ): @Composable () -> Unit {
        val installed = host
        return {
            if (installed == null) {
                MissingHost()
            } else {
                MaterialTheme {
                    Surface {
                        AiChatScreen(
                            host = installed,
                            onClose = onClose,
                            onOpenSettings = onOpenSettings,
                        )
                    }
                }
            }
        }
    }

    override fun settingsScreen(onBack: () -> Unit): @Composable () -> Unit = {
        MaterialTheme {
            Surface {
                AiSettingsScreen(onBack = onBack)
            }
        }
    }

    override fun homeCard(onOpenChat: () -> Unit): @Composable () -> Unit = {
        MaterialTheme {
            AiHomeEntryCard(onOpenChat)
        }
    }
}

@Composable
private fun MissingHost() {
    Text(
        text = "助手未初始化",
        modifier = Modifier.padding(16.dp),
        style = MaterialTheme.typography.bodyMedium,
    )
}

/** The one-line entry on the manager home screen. */
@Composable
private fun AiHomeEntryCard(onOpenChat: () -> Unit) {
    Surface(
        onClick = onOpenChat,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.Send,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = "问问 H123",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}
