package com.sukisu.hui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * 助手设置。
 *
 * 这一页是用户填入自己接口与密钥的唯一入口，因为发布版不带任何键值。
 *
 * 已保存的接口地址与密钥**不回显**：只显示“已配置”，需要更换时重新输入覆盖。
 * 理由很直接——任何能在界面上看到的密钥，装了这个 APK 的人都能抄走；一旦被抄走，
 * 用谁的额度就是别人的事了。真要更换，重新填一次即可，不依赖查看旧值。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved = remember { AiConfig.load(context) }

    var endpoint by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var configured by remember { mutableStateOf(AiConfig.isUserConfigured(context)) }

    fun currentConfig(): AiConfig = AiConfig(
        endpoint = AiConfig.normalizeEndpoint(endpoint.ifBlank { saved.endpoint }),
        apiKey = apiKey.ifBlank { saved.apiKey },
        model = model.ifBlank { saved.model },
        temperature = saved.temperature,
    )

    fun save() {
        val config = currentConfig()
        AiConfig.save(context, config)
        configured = AiConfig.isUserConfigured(context)
        endpoint = ""
        apiKey = ""
        model = ""
        status = if (config.isConfigured) "已保存" else "还需要接口地址、密钥和模型名"
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("H123 设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { save() }) {
                        Icon(Icons.Filled.Check, contentDescription = "保存")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "助手已就绪，可以直接对话。如果想换成你自己的服务，在下面填写三项即可覆盖；" +
                    "已内置的地址与密钥不会显示在这里。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (configured) {
                Text(
                    text = "你已填写过一份配置。要更换就重新填下面三项，留空则保留原值。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Text(
                    text = "下面是可选的：留空就继续用内置服务；三项都填则改成你自己的。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            OutlinedTextField(
                value = endpoint,
                onValueChange = { endpoint = it },
                label = { Text("接口地址") },
                placeholder = { Text(if (configured) "已配置，留空保持不变" else "https://your-gateway.example/v1") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("密钥") },
                placeholder = { Text(if (configured) "已配置，留空保持不变" else "sk-...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                value = model,
                onValueChange = { model = it },
                label = { Text("模型名") },
                placeholder = { Text(if (configured) "已配置，留空保持不变" else "例如 deepseek-chat") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { save() }) { Text("保存") }
                TextButton(
                    enabled = !testing,
                    onClick = {
                        testing = true
                        status = "测试中…"
                        scope.launch {
                            status = AiModelProbe.test(context, currentConfig())
                            testing = false
                        }
                    },
                ) { Text(if (testing) "测试中…" else "测试连接") }
            }

            status?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            OwnerUnlockSection()

            Text(
                text = "额度与计费由你使用的网关决定，本应用不代管额度，也不会把你的密钥发送到别处。" +
                    "已保存的密钥不会在界面上显示，避免被他人抄走。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
