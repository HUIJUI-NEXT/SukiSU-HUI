package com.sukisu.hui.ui.screen.modulerepo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.sukisu.hui.data.model.RepoModule
import com.sukisu.hui.ui.component.SearchStatus

/**
 * Search rules shared by both repository skins.
 *
 * The module screen drives its search from [SearchStatus]; the repository screen reuses that
 * state and that collapse/expand interaction, and adds the two rules this list needs: filtering
 * always runs on the trimmed query, and the raw field text is restored by [rememberRepoSearchQuery]
 * after a configuration change even before the ViewModel emits its first frame.
 */

/** Trimmed query. Blank input means no filter, which restores the full list. */
internal fun repoSearchQuery(raw: String): String = raw.trim()

/** Case-insensitive match on name, id or description. [query] must already be trimmed. */
internal fun repoModuleMatchesQuery(module: RepoModule, query: String): Boolean =
    query.isEmpty() ||
        module.moduleName.contains(query, ignoreCase = true) ||
        module.moduleId.contains(query, ignoreCase = true) ||
        module.summary.contains(query, ignoreCase = true)

/**
 * Filters an already sorted list. `filter` keeps the order of its receiver, so the active
 * [RepoSort] survives the search without a second comparison pass, and a blank query returns the
 * untouched list instead of an empty one.
 */
internal fun List<RepoModule>.filteredByQuery(query: String): List<RepoModule> {
    val text = repoSearchQuery(query)
    if (text.isEmpty()) return this
    return filter { repoModuleMatchesQuery(it, text) }
}

/**
 * Status handed to the Miuix pager. The list is filtered in memory, so there is no load phase, and
 * the repository screen has no separate "default" body: the result slot always renders the current
 * list, which is the full sorted one while the query is blank. EMPTY and LOAD would render nothing
 * in the pager, which is why an empty match has to reach the list slot instead.
 */
internal fun repoSearchDisplayStatus(status: SearchStatus, query: String): SearchStatus =
    status.copy(searchText = query, resultStatus = SearchStatus.ResultStatus.SHOW)

/**
 * Rotation-safe holder for the raw search text. [searchText] is the ViewModel's copy: on a plain
 * configuration change both sides hold the same value and nothing is pushed, and after process
 * death the restored text is pushed into the recreated ViewModel once so the list matches the
 * field the user can see.
 */
@Composable
internal fun rememberRepoSearchQuery(
    searchText: String,
    onQueryChange: (String) -> Unit,
): MutableState<String> {
    val query = rememberSaveable { mutableStateOf(searchText) }
    LaunchedEffect(Unit) {
        if (query.value != searchText) onQueryChange(query.value)
    }
    return query
}
