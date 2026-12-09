package com.sukisu.hui.ui.screen.themestore

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sukisu.hui.data.model.ThemeStoreSourceConfig
import com.sukisu.hui.data.repository.ThemeStoreDefaults
import com.sukisu.hui.data.repository.ThemeStoreRepository
import com.sukisu.hui.ui.navigation3.LocalNavigator
import com.sukisu.hui.ui.viewmodel.SettingsViewModel
import kotlinx.serialization.json.Json

internal const val THEME_SOURCES_RESULT_KEY = "theme_store_sources_changed"

private val ThemeStoreSourceListSaver = listSaver(
    save = { sources ->
        sources.map { source ->
            Json.encodeToString(ThemeStoreSourceConfig.serializer(), source)
        }
    },
    restore = { values ->
        values.mapNotNull { value ->
            runCatching {
                Json.decodeFromString(ThemeStoreSourceConfig.serializer(), value)
            }.getOrNull()
        }
    },
)

internal sealed interface SourceTestState {
    data object Testing : SourceTestState
    data class Success(
        val themes: Int,
        val cached: Boolean,
        val notModified: Boolean,
    ) : SourceTestState
    data class Failure(val message: String) : SourceTestState
}

internal sealed interface SourceHealthState {
    data object Checking : SourceHealthState
    data class Success(
        val ok: Boolean,
        val status: String,
        val latencyMs: Long,
        val databaseLatencyMs: Long?,
        val themes: Int?,
        val pending: Int?,
        val version: String?,
    ) : SourceHealthState
    data class Failure(val message: String) : SourceHealthState
}

internal data class SourceEndpoints(
    val catalog: String,
    val themes: String,
    val previews: String,
    val avatars: String,
    val health: String,
    val tokenHeader: String,
)

/**
 * Source editor entry point.
 *
 * The screen owns the draft state and the save decision; the cards, rows and health labels live in
 * ThemeStoreSourcesParts.kt.
 */
@Composable
fun ThemeStoreSourcesScreen(
    settingsViewModel: SettingsViewModel = viewModel(),
) {
    val settings by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember(context) { ThemeStoreRepository(context) }
    val builtInBases = remember {
        ThemeStoreDefaults.BASE_URLS
            .mapNotNull { ThemeStoreRepository.normalizeBaseUrl(it) }
            .toSet()
    }
    val defaultBaseState = rememberSaveable(settings.themeStoreBaseUrl) {
        mutableStateOf(ThemeStoreDefaults.resolveConfiguredBaseUrl(settings.themeStoreBaseUrl))
    }
    val autoDefaultState = rememberSaveable(settings.themeStoreBaseUrl) {
        mutableStateOf(ThemeStoreDefaults.usesAutoBaseUrl(settings.themeStoreBaseUrl))
    }
    val defaultTokenState = rememberSaveable(settings.themeStoreToken) {
        mutableStateOf(settings.themeStoreToken)
    }
    val showBuiltInTokenState = rememberSaveable { mutableStateOf(false) }
    val extraSourcesState = rememberSaveable(
        settings.themeStoreExtraSources,
        stateSaver = ThemeStoreSourceListSaver,
    ) {
        mutableStateOf(settings.themeStoreExtraSources)
    }
    val testsState = remember { mutableStateOf<Map<String, SourceTestState>>(emptyMap()) }
    val healthChecksState = remember { mutableStateOf<Map<String, SourceHealthState>>(emptyMap()) }
    val showSaveErrorState = remember { mutableStateOf(false) }
    val state = remember(scope, repository, context) {
        SourceEditorState(
            defaultBaseState = defaultBaseState,
            autoDefaultState = autoDefaultState,
            defaultTokenState = defaultTokenState,
            showBuiltInTokenState = showBuiltInTokenState,
            extraSourcesState = extraSourcesState,
            testsState = testsState,
            healthChecksState = healthChecksState,
            saveErrorState = showSaveErrorState,
            scope = scope,
            repository = repository,
            context = context,
        )
    }

    LaunchedEffect(Unit) {
        if (state.keepAutoDefault) {
            state.defaultBase = ThemeStoreDefaults.resolveBestBaseUrl()
        }
    }

    fun save() {
        val normalized = ThemeStoreRepository.normalizeBaseUrl(
            state.defaultBase.ifBlank {
                ThemeStoreDefaults.resolveConfiguredBaseUrl(settings.themeStoreBaseUrl)
            },
        ) ?: run {
            state.showSaveError = true
            return
        }
        val cleaned = cleanedSources(state.extraSources)
        if (cleaned == null) {
            state.showSaveError = true
            return
        }
        settingsViewModel.setThemeStoreBaseUrl(if (state.keepAutoDefault) "" else normalized)
        settingsViewModel.setThemeStoreToken(state.defaultToken.trim())
        settingsViewModel.setThemeStoreAdminUrl("")
        settingsViewModel.setThemeStoreExtraSources(cleaned)
        navigator.setResult(THEME_SOURCES_RESULT_KEY, true)
    }

    ThemeStoreSourcesMaterial(
        state = state,
        builtInBases = builtInBases,
        configuredBaseUrl = settings.themeStoreBaseUrl,
        onSave = ::save,
        onBack = { navigator.pop() },
    )
}

/**
 * Normalizes, trims and dedupes the extra sources. Returns null when any entered URL is invalid so
 * the caller can surface the inline error.
 */
private fun cleanedSources(sources: List<ThemeStoreSourceConfig>): List<ThemeStoreSourceConfig>? {
    val hasInvalid = sources.any { source ->
        source.baseUrl.isNotBlank() &&
            ThemeStoreRepository.normalizeBaseUrl(source.baseUrl) == null
    }
    if (hasInvalid) return null
    return sources
        .filter { it.baseUrl.isNotBlank() }
        .map { source ->
            source.copy(
                name = source.name.trim(),
                baseUrl = ThemeStoreRepository.normalizeBaseUrl(source.baseUrl).orEmpty(),
                token = source.token.trim(),
                adminUrl = "",
            )
        }
        .distinctBy { it.baseUrl }
}

internal fun extraTestKey(source: ThemeStoreSourceConfig): String = "extra:${source.id}"

internal fun endpointsFor(baseUrl: String): SourceEndpoints? {
    val base = ThemeStoreRepository.normalizeBaseUrl(baseUrl) ?: return null
    return SourceEndpoints(
        catalog = base + "catalog.json",
        themes = base + "themes/",
        previews = base + "previews/",
        avatars = base + "avatars/",
        health = base + "health",
        tokenHeader = ThemeStoreRepository.TOKEN_HEADER,
    )
}
