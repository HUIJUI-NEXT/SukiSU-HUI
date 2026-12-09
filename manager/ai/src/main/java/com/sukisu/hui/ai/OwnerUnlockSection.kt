package com.sukisu.hui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Owner keycode entry.
 *
 * The keycode is verified against a public key that ships in the APK; the matching
 * private key never does. Nothing here calls a server, and no keycode is bundled, so
 * a distributed build cannot be unlocked by anyone who does not hold that private key.
 */
@Composable
internal fun OwnerUnlockSection() {
    val context = LocalContext.current
    var unlocked by remember { mutableStateOf(AiOwnerUnlock.isUnlocked(context)) }
    var keycode by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var reveal by remember { mutableStateOf(false) }
    val config = remember { AiConfig.load(context) }

    HorizontalDivider(Modifier.padding(vertical = 8.dp))

    Text("机主解锁", style = MaterialTheme.typography.titleSmall)
    Text(
        text = if (unlocked) {
            "已解锁：H123 在被追问时会说明自己的底层模型。接口地址与密钥不会在此显示。"
        } else {
            "输入你自己的卡密可解锁调试信息。卡密由私钥签发，本 APK 只含公钥，无法伪造。"
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    if (unlocked) {
        Text(
            text = "当前模型：${config.model}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                onClick = {
                    AiOwnerUnlock.lock(context)
                    unlocked = false
                    message = "已重新上锁"
                },
            ) { Text("上锁") }
        }
    } else {
        OutlinedTextField(
            value = keycode,
            onValueChange = { keycode = it },
            label = { Text("卡密") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 4,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                enabled = keycode.isNotBlank(),
                onClick = {
                    AiOwnerUnlock.unlock(context, keycode)
                        .onSuccess {
                            unlocked = true
                            keycode = ""
                            message = "已解锁"
                        }
                        .onFailure { message = it.message ?: "卡密无效" }
                },
            ) { Text("解锁") }
        }
    }

    message?.let {
        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
    }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = "私钥不在本应用内。换机后可重新输入同一卡密；卡密泄露请作废并重新签发。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
