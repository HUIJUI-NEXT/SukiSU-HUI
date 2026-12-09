package com.sukisu.hui.ui.screen.themegallery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sukisu.hui.design.theme.HuiThemeStore
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.design.component.HuiAnimatedLogo
import com.sukisu.hui.design.component.HuiPaletteCard
import com.sukisu.hui.design.component.HuiScreenTitle
import com.sukisu.hui.design.motion.huiStaggeredEntrance
import com.sukisu.hui.design.theme.HuiBuiltinThemes
import com.sukisu.hui.design.theme.HuiPalette
import com.sukisu.hui.design.theme.toColorScheme
import com.sukisu.hui.design.tokens.HuiSpacing

/**
 * Built-in theme gallery.
 *
 * Selecting a palette re-themes this screen immediately rather than writing a preference and
 * asking for a restart. That is the whole point of a gallery: the preview *is* the app, so what
 * you see is what every other screen will look like, not an approximation drawn in a fixed
 * colour scheme.
 */
@Composable
fun ThemeGalleryScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Selection is persisted, not just held in this screen: picking a palette here re-themes the
    // whole app on the next composition, which is the entire point of a gallery.
    val stored by HuiThemeStore.selected(context).collectAsStateWithLifecycle(initialValue = null)
    val palette: HuiPalette = HuiThemeStore.paletteOf(stored)

    val select: (HuiPalette) -> Unit = { picked ->
        scope.launch { HuiThemeStore.select(context, picked.id) }
    }

    // The gallery wraps its own content in the chosen scheme so the effect is real.
    MaterialTheme(colorScheme = palette.toColorScheme(dark = false)) {
        Surface(
            modifier = modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(Modifier.fillMaxSize()) {
                HuiScreenTitle(text = "主题")

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = HuiSpacing.page),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    HuiAnimatedLogo(
                        painter = painterResource(R.drawable.ic_launcher_foreground),
                        size = 120.dp,
                        glowColor = palette.primary,
                        contentDescription = "SukiSU HUI",
                    )
                    Spacer(Modifier.height(HuiSpacing.s))
                    Text(
                        text = palette.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = palette.tagline,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(HuiSpacing.l))
                }

                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(
                        start = HuiSpacing.page,
                        end = HuiSpacing.page,
                        bottom = HuiSpacing.xxl,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
                    verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(
                        items = HuiBuiltinThemes.all,
                        key = { it.id },
                    ) { item ->
                        HuiPaletteCard(
                            palette = item,
                            selected = item.id == palette.id,
                            onClick = { select(item) },
                            modifier = Modifier.huiStaggeredEntrance(
                                HuiBuiltinThemes.all.indexOf(item),
                            ),
                        )
                    }
                }
            }
        }
    }
}