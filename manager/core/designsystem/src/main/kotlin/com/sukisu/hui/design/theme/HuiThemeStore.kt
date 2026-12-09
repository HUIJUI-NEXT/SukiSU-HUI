package com.sukisu.hui.design.theme

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Which built-in palette the user picked.
 *
 * Kept in its own DataStore rather than the upstream settings store: the upstream store is a
 * protobuf schema owned by Nova's settings code, and writing into it from the design system would
 * couple the two and break on every upstream schema change.
 *
 * The selected id is the *only* thing persisted. Everything else (colour scheme, container roles,
 * dark variants) is derived from it, so there is nothing to migrate when the derivation changes.
 */
private val Context.huiThemeStore by preferencesDataStore(name = "hui_theme")

object HuiThemeStore {

    private val KEY = stringPreferencesKey("palette_id")

    fun selected(context: Context): Flow<String> =
        context.huiThemeStore.data.map { it[KEY] ?: HuiBuiltinThemes.Miku.id }

    suspend fun select(context: Context, paletteId: String) {
        context.huiThemeStore.edit { it[KEY] = paletteId }
    }

    /** Resolve a stored id, falling back to the default when it no longer exists. */
    fun paletteOf(paletteId: String?): HuiPalette =
        HuiBuiltinThemes.all.firstOrNull { it.id == paletteId } ?: HuiBuiltinThemes.Miku
}