package com.hui.agent.ui.screens

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hui.agent.ui.components.*
import com.hui.agent.ui.navigation.MoreCatalog
import com.hui.agent.ui.navigation.MoreEntry
import com.hui.agent.ui.navigation.MoreSection
import com.hui.agent.ui.theme.HuiShapes
import com.hui.agent.ui.theme.LocalReduceMotion
import com.hui.agent.ui.theme.LocalOrbitPalette

/** A searchable tool library. Favorites move, rather than duplicate, their tile. */
@Composable
fun MoreScreen(current: String, onSelect: (String) -> Unit, onNavigate: (String) -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("hui_prefs", Context.MODE_PRIVATE) }
    var stars by remember { mutableStateOf(prefs.getStringSet("favorite_tools", emptySet()).orEmpty().toSet()) }
    var search by rememberSaveable { mutableStateOf("") }
    val filtered = remember(search, stars) {
        val needle = search.trim()
        val matches = MoreCatalog.map { section -> section.copy(entries = section.entries.filter {
            listOf(section.title, it.label, it.detail, it.route).any { s -> s.contains(needle, ignoreCase = true) }
        }) }
        val favorites = matches.flatMap { it.entries }.filter { it.route in stars }
        (listOf(MoreSection("常用工具", favorites)) + matches.map { s -> s.copy(entries = s.entries.filterNot { it in favorites }) })
            .filter { it.entries.isNotEmpty() }
    }
    val c = MaterialTheme.colorScheme
    val p = LocalOrbitPalette.current
    val reduced = LocalReduceMotion.current
    val gridState = rememberLazyGridState()
    val large = LocalDensity.current.fontScale > 1.35f
    LaunchedEffect(search) { if (search.isNotEmpty()) gridState.scrollToItem(0) }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        HuiScreenHeader(title = "工具箱", trailing = {
            Text("${MoreCatalog.sumOf { it.entries.size }} 个工具", color = c.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        })
        OutlinedTextField(value = search, onValueChange = { search = it },
            modifier = Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(17.dp),
            placeholder = { Text("搜索模型、Diff、记忆、权限…", color = p.muted) },
            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = p.indigo) },
            trailingIcon = { if (search.isNotEmpty()) IconButton({ search = "" }) { Icon(Icons.Outlined.Close, "清空搜索", tint = p.muted) } },
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = p.raisedTop, focusedContainerColor = p.raisedTop,
                unfocusedBorderColor = p.hairline, focusedBorderColor = p.indigo, cursorColor = p.indigo, focusedTextColor = p.ink, unfocusedTextColor = p.ink))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(if (large) 340.dp else 258.dp), state = gridState,
            contentPadding = PaddingValues(top = 8.dp, bottom = 26.dp), modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (filtered.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                HuiEmptyState("没有匹配的工具", "试试页面名称或关键词。", HuiIllustrationKind.SETTINGS, "查看全部") { search = "" }
            }
            filtered.forEachIndexed { sectionIndex, section ->
                item(key = section.title, span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.padding(top = 12.dp, start = 2.dp, bottom = 3.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(section.title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = p.ink)
                        Text("${section.entries.size}", style = MaterialTheme.typography.labelSmall, color = p.faint)
                    }
                }
                items(section.entries, key = { it.route }) { entry ->
                    val favorite = entry.route in stars
                    ToolTile(entry, favorite, modifier = if (reduced) Modifier else Modifier.animateItem().orbitReveal(sectionIndex.coerceAtMost(3)),
                        onOpen = {
                            if (entry.route != current) {
                                if (entry.isTopLevel) onSelect(entry.route) else onNavigate(entry.route)
                            }
                        }, onStar = {
                            stars = if (favorite) stars - entry.route else stars + entry.route
                            prefs.edit().putStringSet("favorite_tools", stars).apply()
                        })
                }
            }
        }
    }
}

@Composable
private fun ToolTile(entry: MoreEntry, favorite: Boolean, modifier: Modifier, onOpen: () -> Unit, onStar: () -> Unit) {
    val p = LocalOrbitPalette.current
    val tone = when (entry.route) {
        "models", "orchestration", "xiaoli" -> OrbitTone.Indigo
        "editor", "terminal" -> OrbitTone.Aqua
        "env", "hindsight", "about" -> OrbitTone.Violet
        "media", "xiaoli" -> OrbitTone.Peach
        "audit", "appperms" -> OrbitTone.Rose
        else -> OrbitTone.Neutral
    }
    Box(modifier.fillMaxWidth().orbitSurface(OrbitSurface.Raised, 21.dp).clickable(onClick = onOpen)) {
        Row(Modifier.padding(start = 13.dp, end = 4.dp, top = 12.dp, bottom = 12.dp).heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically) {
            OrbitTile(entry.glyph, tone, size = 42.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(entry.label, style = MaterialTheme.typography.titleMedium, color = p.ink)
                Text(entry.detail, style = MaterialTheme.typography.bodySmall, color = p.muted)
            }
            IconToggleButton(favorite, { onStar() }) {
                Icon(if (favorite) Icons.Rounded.Star else Icons.Outlined.StarBorder,
                    (if (favorite) "取消收藏" else "收藏") + entry.label, Modifier.size(21.dp), tint = if (favorite) p.indigo else p.faint)
            }
        }
    }
}
