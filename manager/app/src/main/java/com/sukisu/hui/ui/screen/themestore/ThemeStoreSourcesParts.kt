package com.sukisu.hui.ui.screen.themestore

import com.sukisu.hui.design.tokens.HuiSpacing
import com.sukisu.hui.design.tokens.HuiRadius
import android.annotation.SuppressLint
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.ThemeStoreSourceConfig
import com.sukisu.hui.data.repository.ThemeStoreDefaults
import com.sukisu.hui.data.repository.ThemeStoreHealthError
import com.sukisu.hui.data.repository.ThemeStoreHealthException
import com.sukisu.hui.data.repository.ThemeStoreRepository
import com.sukisu.hui.ui.component.material.ExpressiveScaffold
import com.sukisu.hui.ui.component.material.TopBarBackButton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Draft state of the sources editor.
 *
 * Everything editable below is backed by a `MutableState` created in
 * [ThemeStoreSourcesScreen], so the screen keeps the same recomposition and
 * `rememberSaveable` behaviour it had when these were local variables, while the mutation
 * helpers can live next to the cards that trigger them.
 */
internal class SourceEditorState(
    private val defaultBaseState: MutableState<String>,
    private val autoDefaultState: MutableState<Boolean>,
    private val defaultTokenState: MutableState<String>,
    private val showBuiltInTokenState: MutableState<Boolean>,
    private val extraSourcesState: MutableState<List<ThemeStoreSourceConfig>>,
    private val testsState: MutableState<Map<String, SourceTestState>>,
    private val healthChecksState: MutableState<Map<String, SourceHealthState>>,
    private val saveErrorState: MutableState<Boolean>,
    private val scope: CoroutineScope,
    private val repository: ThemeStoreRepository,
    private val context: Context,
) {
    var defaultBase: String by defaultBaseState
    var keepAutoDefault: Boolean by autoDefaultState
    var defaultToken: String by defaultTokenState
    var showBuiltInToken: Boolean by showBuiltInTokenState
    var extraSources: List<ThemeStoreSourceConfig> by extraSourcesState
    var tests: Map<String, SourceTestState> by testsState
    var healthChecks: Map<String, SourceHealthState> by healthChecksState
    var showSaveError: Boolean by saveErrorState

    fun clearDefaultChecks() {
        tests = tests - "default"
        healthChecks = healthChecks - "default"
        showSaveError = false
    }

    fun updateExtra(index: Int, source: ThemeStoreSourceConfig) {
        extraSources = extraSources.toMutableList().also { it[index] = source }
        tests = tests - extraTestKey(source)
        healthChecks = healthChecks - extraTestKey(source)
        showSaveError = false
    }

    fun removeExtra(index: Int) {
        val source = extraSources.getOrNull(index)
        extraSources = extraSources.toMutableList().also { it.removeAt(index) }
        if (source != null) {
            tests = tests - extraTestKey(source)
            healthChecks = healthChecks - extraTestKey(source)
        }
        showSaveError = false
    }

    fun addExtra() {
        extraSources = extraSources + ThemeStoreSourceConfig(id = UUID.randomUUID().toString())
    }

    fun showToken() {
        showBuiltInToken = true
    }

    @SuppressLint("LocalContextGetResourceValueCall")
    fun testSource(key: String, baseUrl: String, token: String) {
        val normalized = ThemeStoreRepository.normalizeBaseUrl(baseUrl)
        if (normalized == null) {
            val message = context.getString(R.string.theme_store_source_invalid)
            tests = tests + (key to SourceTestState.Failure(message))
            healthChecks = healthChecks + (key to SourceHealthState.Failure(message))
            return
        }
        tests = tests + (key to SourceTestState.Testing)
        healthChecks = healthChecks + (key to SourceHealthState.Checking)
        // Catalog and health run in parallel so one click checks both.
        scope.launch {
            val result = repository.loadCatalog(normalized, token)
            tests = tests + (
                key to result.fold(
                    onSuccess = {
                        SourceTestState.Success(
                            themes = it.catalog.themes.size,
                            cached = it.fromCache,
                            notModified = it.notModified,
                        )
                    },
                    onFailure = {
                        SourceTestState.Failure(
                            it.message?.takeIf { message -> message.isNotBlank() }
                                ?: context.getString(R.string.theme_store_source_test_failed),
                        )
                    },
                )
                )
        }
        scope.launch {
            val result = repository.checkHealth(normalized, token)
            healthChecks = healthChecks + (
                key to result.fold(
                    onSuccess = { value ->
                        val health = value.health
                        SourceHealthState.Success(
                            ok = health.ok,
                            status = health.status.ifBlank {
                                if (health.ok) "ok" else "down"
                            },
                            latencyMs = value.latencyMs,
                            databaseLatencyMs = health.checks.database.latencyMs,
                            themes = health.checks.catalog.themes,
                            pending = health.checks.pending.count,
                            version = health.version.takeIf { it.isNotBlank() },
                        )
                    },
                    onFailure = { error ->
                        val message = when (error) {
                            is ThemeStoreHealthException -> when (error.error) {
                                ThemeStoreHealthError.INVALID_URL ->
                                    context.getString(R.string.theme_store_source_invalid)
                                ThemeStoreHealthError.NON_JSON ->
                                    context.getString(R.string.theme_store_health_non_json)
                                ThemeStoreHealthError.EMPTY_RESPONSE ->
                                    context.getString(R.string.theme_store_health_empty)
                                ThemeStoreHealthError.INVALID_RESPONSE ->
                                    context.getString(R.string.theme_store_health_invalid_response)
                                ThemeStoreHealthError.HTTP -> context.getString(
                                    R.string.theme_store_health_http_error,
                                    error.httpStatus ?: 0,
                                )
                            }
                            else -> context.getString(
                                R.string.theme_store_health_network_error,
                            )
                        }
                        SourceHealthState.Failure(message)
                    },
                )
                )
        }
    }

    fun resetAccess(base: String, fallbackBaseUrl: String) {
        val normalizedDefault = ThemeStoreRepository.normalizeBaseUrl(
            defaultBase.ifBlank { ThemeStoreDefaults.resolveConfiguredBaseUrl(fallbackBaseUrl) },
        )
        scope.launch {
            repository.resetAccess(base).onSuccess {
                if (ThemeStoreRepository.normalizeBaseUrl(base) == normalizedDefault) defaultToken = ""
                extraSources = extraSources.map { source ->
                    if (
                        ThemeStoreRepository.normalizeBaseUrl(source.baseUrl) ==
                        ThemeStoreRepository.normalizeBaseUrl(base)
                    ) {
                        source.copy(token = "")
                    } else {
                        source
                    }
                }
                tests = emptyMap()
                healthChecks = emptyMap()
            }.onFailure { error ->
                tests = tests + ("default" to SourceTestState.Failure(error.message.orEmpty()))
            }
        }
    }
}

@Composable
internal fun ThemeStoreSourcesMaterial(
    state: SourceEditorState,
    builtInBases: Set<String>,
    configuredBaseUrl: String,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    val normalizedDefault = ThemeStoreRepository.normalizeBaseUrl(
        state.defaultBase.ifBlank { ThemeStoreDefaults.resolveConfiguredBaseUrl(configuredBaseUrl) },
    )
    val isBuiltIn = normalizedDefault != null && normalizedDefault in builtInBases
    val showDefaultToken = state.showBuiltInToken || !isBuiltIn || state.defaultToken.isNotBlank()
    val effectiveDefaultBase = state.defaultBase.ifBlank {
        ThemeStoreDefaults.resolveConfiguredBaseUrl(configuredBaseUrl)
    }
    val effectiveDefaultToken = state.defaultToken.trim().ifBlank {
        ""
    }

    ExpressiveScaffold(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        topBar = {
            TopAppBar(
                navigationIcon = { TopBarBackButton(onClick = onBack) },
                title = {
                    Text(
                        text = stringResource(R.string.theme_store_sources),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                actions = {
                    TextButton(onClick = onSave) {
                        Text(stringResource(R.string.theme_store_save))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                windowInsets = WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                ),
            )
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
        ),
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
        ) {
            item(key = "summary") {
                SourcesSummaryCard()
            }
            if (state.showSaveError) {
                item(key = "save-error") {
                    SourcesSaveErrorNotice()
                }
            }
            item(key = "default") {
                SourcesDefaultCard(
                    state = state,
                    isBuiltIn = isBuiltIn,
                    showToken = showDefaultToken,
                    endpoints = endpointsFor(effectiveDefaultBase),
                    test = state.tests["default"],
                    health = state.healthChecks["default"],
                    onTest = {
                        state.testSource("default", effectiveDefaultBase, effectiveDefaultToken)
                    },
                    onResetAccess = { base -> state.resetAccess(base, configuredBaseUrl) },
                )
            }
            if (state.extraSources.isNotEmpty()) {
                item(key = "extra-title") {
                    SourcesExtraTitle()
                }
            }
            itemsIndexed(
                state.extraSources,
                key = { index, source -> source.id.ifBlank { "extra-$index" } },
            ) { index, source ->
                SourcesExtraCard(
                    state = state,
                    index = index,
                    source = source,
                    test = state.tests[extraTestKey(source)],
                    health = state.healthChecks[extraTestKey(source)],
                    onResetAccess = { base -> state.resetAccess(base, configuredBaseUrl) },
                )
            }
            item(key = "add") {
                SourcesAddButton(onAdd = { state.addExtra() })
            }
            item(key = "bottom-inset") {
                Spacer(
                    Modifier.height(
                        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 20.dp,
                    ),
                )
            }
        }
    }
}

@Composable
private fun SourcesSummaryCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(HuiRadius.card),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.theme_store_sources_summary),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.theme_store_upload_default_only),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun SourcesSaveErrorNotice() {
    Text(
        text = stringResource(R.string.theme_store_save_invalid),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun SourcesDefaultCard(
    state: SourceEditorState,
    isBuiltIn: Boolean,
    showToken: Boolean,
    endpoints: SourceEndpoints?,
    test: SourceTestState?,
    health: SourceHealthState?,
    onTest: () -> Unit,
    onResetAccess: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(HuiSpacing.s)) {
        ThemeStoreDefaultMirrorPicker(
            selected = if (state.keepAutoDefault) null else state.defaultBase,
            onSelect = { selected ->
                if (selected == null) {
                    state.keepAutoDefault = true
                    state.defaultBase = ThemeStoreDefaults.resolveBestBaseUrl()
                } else {
                    state.keepAutoDefault = false
                    state.defaultBase = selected
                }
                state.clearDefaultChecks()
            },
        )
        SourceCardMaterial(
            title = stringResource(R.string.theme_store_default_source),
            subtitle = stringResource(R.string.theme_store_capability_upload),
            baseUrl = state.defaultBase,
            onBaseUrlChange = { value ->
                state.defaultBase = value
                state.clearDefaultChecks()
            },
            token = state.defaultToken,
            onTokenChange = { value ->
                state.defaultToken = value
                state.clearDefaultChecks()
            },
            showToken = showToken,
            onShowToken = { state.showToken() },
            isBuiltIn = isBuiltIn,
            endpoints = endpoints,
            test = test,
            onTest = onTest,
            onResetAccess = { onResetAccess(state.defaultBase) },
            health = health,
        )
    }
}

@Composable
private fun SourcesExtraTitle() {
    Text(
        text = stringResource(R.string.theme_store_extra_sources),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp),
    )
}

@Composable
private fun SourcesExtraCard(
    state: SourceEditorState,
    index: Int,
    source: ThemeStoreSourceConfig,
    test: SourceTestState?,
    health: SourceHealthState?,
    onResetAccess: (String) -> Unit,
) {
    SourceCardMaterial(
        title = source.name.ifBlank { stringResource(R.string.theme_store_source_unnamed) },
        subtitle = stringResource(R.string.theme_store_capability_read),
        baseUrl = source.baseUrl,
        onBaseUrlChange = { state.updateExtra(index, source.copy(baseUrl = it)) },
        token = source.token,
        onTokenChange = { state.updateExtra(index, source.copy(token = it)) },
        showToken = true,
        onShowToken = null,
        isBuiltIn = false,
        endpoints = endpointsFor(source.baseUrl),
        test = test,
        onTest = { state.testSource(extraTestKey(source), source.baseUrl, source.token) },
        onResetAccess = { onResetAccess(source.baseUrl) },
        health = health,
        name = source.name,
        onNameChange = { state.updateExtra(index, source.copy(name = it)) },
        onRemove = { state.removeExtra(index) },
    )
}

@Composable
private fun SourcesAddButton(onAdd: () -> Unit) {
    TextButton(
        onClick = onAdd,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.size(4.dp))
        Text(stringResource(R.string.theme_store_add_source))
    }
}

/**
 * Manual mirror choice. "Automatic" follows the region/VPN rule; picking a
 * built-in mirror stores it forever, so later region changes cannot override
 * the user's choice.
 */
@Composable
internal fun ThemeStoreDefaultMirrorPicker(
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    val normalizedSelected = selected?.let { ThemeStoreRepository.normalizeBaseUrl(it) }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        verticalArrangement = Arrangement.spacedBy(HuiSpacing.xs),
    ) {
        FilterChip(
            selected = normalizedSelected == null,
            onClick = { onSelect(null) },
            label = { Text(stringResource(R.string.theme_store_default_auto)) },
            shapes = FilterChipDefaults.shapes(),
        )
        ThemeStoreDefaults.BASE_URLS.forEach { base ->
            val normalized = ThemeStoreRepository.normalizeBaseUrl(base) ?: return@forEach
            FilterChip(
                selected = normalizedSelected == normalized,
                onClick = { onSelect(normalized) },
                label = {
                    Text(
                        base.removePrefix("https://")
                            .removePrefix("http://")
                            .trimEnd('/'),
                    )
                },
                shapes = FilterChipDefaults.shapes(),
            )
        }
    }
}

@Composable
private fun SourceCardMaterial(
    title: String,
    subtitle: String,
    baseUrl: String,
    onBaseUrlChange: (String) -> Unit,
    token: String,
    onTokenChange: (String) -> Unit,
    showToken: Boolean,
    onShowToken: (() -> Unit)?,
    isBuiltIn: Boolean,
    endpoints: SourceEndpoints?,
    test: SourceTestState?,
    onTest: () -> Unit,
    onResetAccess: () -> Unit,
    health: SourceHealthState?,
    name: String? = null,
    onNameChange: ((String) -> Unit)? = null,
    onRemove: (() -> Unit)? = null,
) {
    var endpointsExpanded by rememberSaveable { mutableStateOf(false) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(HuiRadius.card),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        ) {
            SourceCardHeader(
                title = title,
                subtitle = subtitle,
                onRemove = onRemove,
            )
            if (name != null && onNameChange != null) {
                OutlinedTextField(
                    value = name,
                    onValueChange = onNameChange,
                    label = { Text(stringResource(R.string.theme_store_source_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = baseUrl,
                onValueChange = onBaseUrlChange,
                label = { Text(stringResource(R.string.theme_store_url)) },
                singleLine = true,
                supportingText = {
                    Text(stringResource(R.string.theme_store_url_hint))
                },
                modifier = Modifier.fillMaxWidth(),
            )
            SourceTokenSection(
                token = token,
                onTokenChange = onTokenChange,
                showToken = showToken,
                onShowToken = onShowToken,
                isBuiltIn = isBuiltIn,
            )
            TextButton(onClick = onResetAccess) {
                Text(stringResource(R.string.theme_store_device_reauthorize))
            }
            SourceEndpointsSection(
                endpoints = endpoints,
                expanded = endpointsExpanded,
                onToggle = { endpointsExpanded = !endpointsExpanded },
            )
            SourceStatusRow(
                test = test,
                health = health,
                onTest = onTest,
            )
        }
    }
}

@Composable
private fun SourceCardHeader(
    title: String,
    subtitle: String,
    onRemove: (() -> Unit)?,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = stringResource(R.string.theme_store_remove_source),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun SourceTokenSection(
    token: String,
    onTokenChange: (String) -> Unit,
    showToken: Boolean,
    onShowToken: (() -> Unit)?,
    isBuiltIn: Boolean,
) {
    if (showToken) {
        OutlinedTextField(
            value = token,
            onValueChange = onTokenChange,
            label = { Text(stringResource(R.string.theme_store_token)) },
            singleLine = true,
            supportingText = {
                Text(
                    stringResource(
                        if (isBuiltIn) R.string.theme_store_builtin_token_hint
                        else R.string.theme_store_token_hint,
                    ),
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.theme_store_token_hidden),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (onShowToken != null) {
                TextButton(onClick = onShowToken) {
                    Text(stringResource(R.string.theme_store_change_token))
                }
            }
        }
    }
}

@Composable
private fun SourceEndpointsSection(
    endpoints: SourceEndpoints?,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.theme_store_source_endpoints),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        if (endpoints == null) {
            Text(
                text = stringResource(R.string.theme_store_source_invalid),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        TextButton(onClick = onToggle) {
            Text(
                stringResource(
                    if (expanded) R.string.theme_store_collapse_endpoints
                    else R.string.theme_store_expand_endpoints,
                ),
            )
        }
    }
    if (expanded) {
        EndpointRowsMaterial(endpoints = endpoints)
    }
}

@Composable
private fun SourceStatusRow(
    test: SourceTestState?,
    health: SourceHealthState?,
    onTest: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.xxs),
        ) {
            SourceTestTextMaterial(test)
            SourceHealthTextMaterial(health)
        }
        TextButton(
            onClick = onTest,
            enabled = test != SourceTestState.Testing &&
                health != SourceHealthState.Checking,
        ) {
            Text(stringResource(R.string.theme_store_source_test))
        }
    }
}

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
