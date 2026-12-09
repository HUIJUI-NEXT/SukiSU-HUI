package com.sukisu.hui.ui.component.themeimport

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as MaterialText
import androidx.compose.material3.TextButton as MaterialTextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.ui.component.material.ExpressiveDialog
import com.sukisu.hui.ui.screen.settings.ThemePackageOptions
import com.sukisu.hui.ui.theme.MaterialExpressivePalette
import com.sukisu.hui.ui.util.CustomTextGroup
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.CheckboxLocation
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * State and section bodies for [ThemeOptionsDialog].
 *
 * [ThemeOptionsUi] owns the nineteen saveable flags by reference: the dialog still creates each
 * one with its own `rememberSaveable { mutableStateOf(...) }`, in the original order, so every
 * saveable slot and every restore path is unchanged. Nothing here decides what the dialog
 * returns — [ThemeOptionsUi.toOptions] only maps flags onto [ThemePackageOptions].
 *
 * The list sections are `LazyListScope` extensions, which is what keeps the item sequence in
 * [MiuixOptionsDialog] identical to the original inline body: same items, same order, same
 * default index keys.
 */

/** One mutable flag per checkbox, in the order the dialog declares them. */
@Stable
internal class ThemeOptionsUi(
    val colors: MutableState<Boolean>,
    val customColors: MutableState<Boolean>,
    val imageEffects: MutableState<Boolean>,
    val backgroundImage: MutableState<Boolean>,
    val backgroundAppearance: MutableState<Boolean>,
    val homeCardImage: MutableState<Boolean>,
    val stickers: MutableState<Boolean>,
    val homeCardDisplay: MutableState<Boolean>,
    val appIcon: MutableState<Boolean>,
    val customTexts: MutableState<Boolean>,
    val customTextHome: MutableState<Boolean>,
    val customTextPageMain: MutableState<Boolean>,
    val customTextPageFeature: MutableState<Boolean>,
    val customTextSettings: MutableState<Boolean>,
    val interfaceMode: MutableState<Boolean>,
    val interfaceSwitches: MutableState<Boolean>,
    val interactionBehavior: MutableState<Boolean>,
    val moduleDisplay: MutableState<Boolean>,
    val bottomBarIcons: MutableState<Boolean>,
) {
    /** Checked text groups, intersected with what the package actually carries. */
    fun selectedTextGroups(available: Set<CustomTextGroup>): Set<CustomTextGroup> = buildSet {
        if (customTextHome.value) add(CustomTextGroup.HOME)
        if (customTextPageMain.value) add(CustomTextGroup.PAGE_MAIN)
        if (customTextPageFeature.value) add(CustomTextGroup.PAGE_FEATURE)
        if (customTextSettings.value) add(CustomTextGroup.SETTINGS)
    }.intersect(available)

    fun setTextGroupChecked(group: CustomTextGroup, checked: Boolean) {
        when (group) {
            CustomTextGroup.HOME -> customTextHome.value = checked
            CustomTextGroup.PAGE_MAIN -> customTextPageMain.value = checked
            CustomTextGroup.PAGE_FEATURE -> customTextPageFeature.value = checked
            CustomTextGroup.SETTINGS -> customTextSettings.value = checked
        }
    }

    /** The flags as the package they describe. The `has*` gates are applied as they always were. */
    fun toOptions(
        hasBackgroundImage: Boolean,
        hasCardImage: Boolean,
        hasStickers: Boolean,
        hasAppIcon: Boolean,
        hasCustomColors: Boolean,
        hasImageEffects: Boolean,
        hasBottomBarIcons: Boolean,
        availableCustomTextGroups: Set<CustomTextGroup>,
    ): ThemePackageOptions = ThemePackageOptions(
        colors = colors.value,
        backgroundImage = backgroundImage.value && hasBackgroundImage,
        backgroundAppearance = backgroundAppearance.value,
        homeCardImage = homeCardImage.value && hasCardImage,
        stickers = stickers.value && hasStickers,
        homeCardDisplay = homeCardDisplay.value,
        appIcon = appIcon.value && hasAppIcon,
        customTexts = customTexts.value && availableCustomTextGroups.isNotEmpty(),
        customTextGroups = selectedTextGroups(availableCustomTextGroups),
        interfaceMode = interfaceMode.value,
        interfaceSwitches = interfaceSwitches.value,
        interactionBehavior = interactionBehavior.value,
        moduleDisplay = moduleDisplay.value,
        customColors = customColors.value && hasCustomColors,
        imageEffects = imageEffects.value && hasImageEffects,
        bottomBarIcons = bottomBarIcons.value && hasBottomBarIcons,
    )
}

/** Miuix rendering: option list, footer with upload, then cancel/confirm. */
@Composable
internal fun MiuixOptionsDialog(
    ui: ThemeOptionsUi,
    options: ThemePackageOptions,
    availableCustomTextGroups: Set<CustomTextGroup>,
    title: String,
    message: String,
    formatVersion: Int?,
    adaptive: Boolean,
    adaptiveNotice: Int,
    hasCustomColors: Boolean,
    hasBackgroundImage: Boolean,
    hasCardImage: Boolean,
    hasStickers: Boolean,
    hasAppIcon: Boolean,
    hasImageEffects: Boolean,
    hasBottomBarIcons: Boolean,
    onDismissRequest: () -> Unit,
    onConfirm: (ThemePackageOptions) -> Unit,
    onUpload: ((ThemePackageOptions) -> Unit)?,
) {
    OverlayDialog(
        show = true,
        title = title,
        summary = message,
        onDismissRequest = onDismissRequest,
        insideMargin = DpSize(0.dp, 24.dp),
        content = {
            Column(modifier = Modifier.heightIn(max = 500.dp)) {
                LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                    miuixInfoItems(formatVersion, adaptive, adaptiveNotice)
                    miuixColorItems(ui, hasCustomColors)
                    miuixBackgroundItems(ui, hasBackgroundImage, hasImageEffects)
                    miuixCardItems(ui, hasCardImage, hasStickers)
                    miuixIconTextItems(ui, hasAppIcon, availableCustomTextGroups)
                    miuixBottomBarItems(ui, hasBottomBarIcons)
                    miuixOtherItems(ui)
                }
                Spacer(Modifier.height(12.dp))
                if (onUpload != null) {
                    TextButton(
                        text = stringResource(R.string.theme_upload_to_store),
                        onClick = { onUpload(options) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp),
                    )
                }
                Row(
                    modifier = Modifier.padding(horizontal = 24.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(
                        text = stringResource(R.string.cancel),
                        onClick = onDismissRequest,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(20.dp))
                    TextButton(
                        text = stringResource(R.string.confirm),
                        onClick = { onConfirm(options) },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                    )
                }
            }
        },
    )
}

/** Material rendering of the same options, with the same rows in the same order. */
@Composable
internal fun MaterialOptionsDialog(
    ui: ThemeOptionsUi,
    options: ThemePackageOptions,
    availableCustomTextGroups: Set<CustomTextGroup>,
    title: String,
    message: String,
    formatVersion: Int?,
    adaptive: Boolean,
    adaptiveNotice: Int,
    hasCustomColors: Boolean,
    hasBackgroundImage: Boolean,
    hasCardImage: Boolean,
    hasStickers: Boolean,
    hasAppIcon: Boolean,
    hasImageEffects: Boolean,
    hasBottomBarIcons: Boolean,
    onDismissRequest: () -> Unit,
    onConfirm: (ThemePackageOptions) -> Unit,
    onUpload: ((ThemePackageOptions) -> Unit)?,
) {
    MaterialExpressivePalette {
        ExpressiveDialog(
            onDismissRequest = onDismissRequest,
            title = { MaterialText(title) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                ) {
                    materialInfoTexts(message, formatVersion, adaptive, adaptiveNotice)
                    MaterialColorRows(ui, hasCustomColors)
                    MaterialBackgroundRows(ui, hasBackgroundImage, hasImageEffects)
                    MaterialCardRows(ui, hasCardImage, hasStickers)
                    MaterialIconTextRows(ui, hasAppIcon, availableCustomTextGroups)
                    MaterialBottomBarRows(ui, hasBottomBarIcons)
                    MaterialOtherRows(ui)
                    if (onUpload != null) {
                        MaterialTextButton(
                            onClick = { onUpload(options) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                        ) {
                            MaterialText(stringResource(R.string.theme_upload_to_store))
                        }
                    }
                }
            },
            confirmButton = {
                MaterialTextButton(onClick = { onConfirm(options) }) {
                    MaterialText(stringResource(R.string.confirm))
                }
            },
            dismissButton = {
                MaterialTextButton(onClick = onDismissRequest) {
                    MaterialText(stringResource(R.string.cancel))
                }
            },
        )
    }
}

// ---------------------------------------------------------------- miuix list items

internal fun LazyListScope.miuixInfoItems(
    formatVersion: Int?,
    adaptive: Boolean,
    adaptiveNotice: Int,
) {
    if (formatVersion != null) {
        item {
            MiuixInfoLine(
                stringResource(R.string.theme_package_format_version, formatVersion),
            )
        }
    }
    if (adaptive) {
        item { MiuixInfoLine(stringResource(adaptiveNotice)) }
    }
}

internal fun LazyListScope.miuixColorItems(ui: ThemeOptionsUi, hasCustomColors: Boolean) {
    item { OptionGroupLabel(stringResource(R.string.settings_section_colors)) }
    item {
        MiuixOptionRow(
            title = stringResource(R.string.theme_opt_colors),
            checked = ui.colors.value,
            onCheckedChange = { ui.colors.value = it },
        )
    }
    if (hasCustomColors) {
        item {
            MiuixOptionRow(
                title = stringResource(R.string.theme_opt_custom_colors),
                checked = ui.customColors.value,
                onCheckedChange = { ui.customColors.value = it },
                nested = true,
            )
        }
    }
}

internal fun LazyListScope.miuixBackgroundItems(
    ui: ThemeOptionsUi,
    hasBackgroundImage: Boolean,
    hasImageEffects: Boolean,
) {
    item { OptionGroupLabel(stringResource(R.string.settings_section_background)) }
    if (hasBackgroundImage) {
        item {
            MiuixOptionRow(
                title = stringResource(R.string.theme_opt_background_image),
                checked = ui.backgroundImage.value,
                onCheckedChange = { ui.backgroundImage.value = it },
            )
        }
    }
    item {
        MiuixOptionRow(
            title = stringResource(R.string.theme_opt_background_appearance),
            checked = ui.backgroundAppearance.value,
            onCheckedChange = { ui.backgroundAppearance.value = it },
        )
    }
    if (hasImageEffects) {
        item {
            MiuixOptionRow(
                title = stringResource(R.string.theme_opt_image_effects),
                checked = ui.imageEffects.value,
                onCheckedChange = { ui.imageEffects.value = it },
                nested = true,
            )
        }
    }
}

internal fun LazyListScope.miuixCardItems(
    ui: ThemeOptionsUi,
    hasCardImage: Boolean,
    hasStickers: Boolean,
) {
    item { OptionGroupLabel(stringResource(R.string.settings_section_home_card)) }
    if (hasCardImage) {
        item {
            MiuixOptionRow(
                title = stringResource(R.string.theme_opt_home_card_image),
                checked = ui.homeCardImage.value,
                onCheckedChange = { ui.homeCardImage.value = it },
            )
        }
    }
    if (hasStickers) {
        item {
            MiuixOptionRow(
                title = stringResource(R.string.theme_opt_stickers),
                checked = ui.stickers.value,
                onCheckedChange = { ui.stickers.value = it },
            )
        }
    }
    item {
        MiuixOptionRow(
            title = stringResource(R.string.theme_opt_home_card_display),
            checked = ui.homeCardDisplay.value,
            onCheckedChange = { ui.homeCardDisplay.value = it },
        )
    }
}

internal fun LazyListScope.miuixIconTextItems(
    ui: ThemeOptionsUi,
    hasAppIcon: Boolean,
    availableCustomTextGroups: Set<CustomTextGroup>,
) {
    item { OptionGroupLabel(stringResource(R.string.settings_section_icon_text)) }
    if (hasAppIcon) {
        item {
            MiuixOptionRow(
                title = stringResource(R.string.theme_opt_app_icon),
                checked = ui.appIcon.value,
                onCheckedChange = { ui.appIcon.value = it },
            )
        }
    }
    if (availableCustomTextGroups.isNotEmpty()) {
        item {
            MiuixOptionRow(
                title = stringResource(R.string.theme_opt_custom_texts),
                checked = ui.customTexts.value,
                onCheckedChange = { ui.customTexts.value = it },
            )
        }
        if (ui.customTexts.value) {
            items(
                CustomTextGroup.entries.filter { it in availableCustomTextGroups },
            ) { group ->
                MiuixOptionRow(
                    title = stringResource(group.titleRes),
                    checked = group in ui.selectedTextGroups(availableCustomTextGroups),
                    onCheckedChange = { ui.setTextGroupChecked(group, it) },
                    nested = true,
                )
            }
        }
    }
}

internal fun LazyListScope.miuixBottomBarItems(ui: ThemeOptionsUi, hasBottomBarIcons: Boolean) {
    if (hasBottomBarIcons) {
        item { OptionGroupLabel(stringResource(R.string.settings_section_bottom_bar)) }
        item {
            MiuixOptionRow(
                title = stringResource(R.string.theme_opt_bottom_bar_icons),
                checked = ui.bottomBarIcons.value,
                onCheckedChange = { ui.bottomBarIcons.value = it },
            )
        }
    }
}

internal fun LazyListScope.miuixOtherItems(ui: ThemeOptionsUi) {
    item { OptionGroupLabel(stringResource(R.string.theme_opt_other)) }
    item {
        MiuixOptionRow(
            title = stringResource(R.string.theme_opt_interface_mode),
            checked = ui.interfaceMode.value,
            onCheckedChange = { ui.interfaceMode.value = it },
        )
    }
    item {
        MiuixOptionRow(
            title = stringResource(R.string.theme_opt_interface_switches),
            checked = ui.interfaceSwitches.value,
            onCheckedChange = { ui.interfaceSwitches.value = it },
        )
    }
    item {
        MiuixOptionRow(
            title = stringResource(R.string.theme_opt_interaction),
            checked = ui.interactionBehavior.value,
            onCheckedChange = { ui.interactionBehavior.value = it },
        )
    }
    item {
        MiuixOptionRow(
            title = stringResource(R.string.theme_opt_module_display),
            checked = ui.moduleDisplay.value,
            onCheckedChange = { ui.moduleDisplay.value = it },
        )
    }
}

// ---------------------------------------------------------------- material rows

@Composable
private fun materialInfoTexts(
    message: String,
    formatVersion: Int?,
    adaptive: Boolean,
    adaptiveNotice: Int,
) {
    MaterialText(
        text = message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (formatVersion != null) {
        MaterialText(
            text = stringResource(R.string.theme_package_format_version, formatVersion),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
    if (adaptive) {
        MaterialText(
            text = stringResource(adaptiveNotice),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun MaterialColorRows(ui: ThemeOptionsUi, hasCustomColors: Boolean) {
    MaterialOptionGroupLabel(stringResource(R.string.settings_section_colors))
    MaterialCheckboxRow(
        title = stringResource(R.string.theme_opt_colors),
        checked = ui.colors.value,
        onCheckedChange = { ui.colors.value = it },
    )
    if (hasCustomColors) {
        MaterialCheckboxRow(
            title = stringResource(R.string.theme_opt_custom_colors),
            checked = ui.customColors.value,
            onCheckedChange = { ui.customColors.value = it },
            modifier = Modifier.padding(start = 16.dp),
        )
    }
}

@Composable
private fun MaterialBackgroundRows(
    ui: ThemeOptionsUi,
    hasBackgroundImage: Boolean,
    hasImageEffects: Boolean,
) {
    MaterialOptionGroupLabel(stringResource(R.string.settings_section_background))
    if (hasBackgroundImage) {
        MaterialCheckboxRow(
            title = stringResource(R.string.theme_opt_background_image),
            checked = ui.backgroundImage.value,
            onCheckedChange = { ui.backgroundImage.value = it },
        )
    }
    MaterialCheckboxRow(
        title = stringResource(R.string.theme_opt_background_appearance),
        checked = ui.backgroundAppearance.value,
        onCheckedChange = { ui.backgroundAppearance.value = it },
    )
    if (hasImageEffects) {
        MaterialCheckboxRow(
            title = stringResource(R.string.theme_opt_image_effects),
            checked = ui.imageEffects.value,
            onCheckedChange = { ui.imageEffects.value = it },
            modifier = Modifier.padding(start = 16.dp),
        )
    }
}

@Composable
private fun MaterialCardRows(ui: ThemeOptionsUi, hasCardImage: Boolean, hasStickers: Boolean) {
    MaterialOptionGroupLabel(stringResource(R.string.settings_section_home_card))
    if (hasCardImage) {
        MaterialCheckboxRow(
            title = stringResource(R.string.theme_opt_home_card_image),
            checked = ui.homeCardImage.value,
            onCheckedChange = { ui.homeCardImage.value = it },
        )
    }
    if (hasStickers) {
        MaterialCheckboxRow(
            title = stringResource(R.string.theme_opt_stickers),
            checked = ui.stickers.value,
            onCheckedChange = { ui.stickers.value = it },
        )
    }
    MaterialCheckboxRow(
        title = stringResource(R.string.theme_opt_home_card_display),
        checked = ui.homeCardDisplay.value,
        onCheckedChange = { ui.homeCardDisplay.value = it },
    )
}

@Composable
private fun MaterialIconTextRows(
    ui: ThemeOptionsUi,
    hasAppIcon: Boolean,
    availableCustomTextGroups: Set<CustomTextGroup>,
) {
    MaterialOptionGroupLabel(stringResource(R.string.settings_section_icon_text))
    if (hasAppIcon) {
        MaterialCheckboxRow(
            title = stringResource(R.string.theme_opt_app_icon),
            checked = ui.appIcon.value,
            onCheckedChange = { ui.appIcon.value = it },
        )
    }
    if (availableCustomTextGroups.isNotEmpty()) {
        MaterialCheckboxRow(
            title = stringResource(R.string.theme_opt_custom_texts),
            checked = ui.customTexts.value,
            onCheckedChange = { ui.customTexts.value = it },
        )
        if (ui.customTexts.value) {
            CustomTextGroup.entries
                .filter { it in availableCustomTextGroups }
                .forEach { group ->
                    MaterialCheckboxRow(
                        title = stringResource(group.titleRes),
                        checked = group in ui.selectedTextGroups(availableCustomTextGroups),
                        onCheckedChange = { ui.setTextGroupChecked(group, it) },
                        modifier = Modifier.padding(start = 16.dp),
                    )
                }
        }
    }
}

@Composable
private fun MaterialBottomBarRows(ui: ThemeOptionsUi, hasBottomBarIcons: Boolean) {
    if (hasBottomBarIcons) {
        MaterialOptionGroupLabel(stringResource(R.string.settings_section_bottom_bar))
        MaterialCheckboxRow(
            title = stringResource(R.string.theme_opt_bottom_bar_icons),
            checked = ui.bottomBarIcons.value,
            onCheckedChange = { ui.bottomBarIcons.value = it },
        )
    }
}

@Composable
private fun MaterialOtherRows(ui: ThemeOptionsUi) {
    MaterialOptionGroupLabel(stringResource(R.string.theme_opt_other))
    MaterialCheckboxRow(
        title = stringResource(R.string.theme_opt_interface_mode),
        checked = ui.interfaceMode.value,
        onCheckedChange = { ui.interfaceMode.value = it },
    )
    MaterialCheckboxRow(
        title = stringResource(R.string.theme_opt_interface_switches),
        checked = ui.interfaceSwitches.value,
        onCheckedChange = { ui.interfaceSwitches.value = it },
    )
    MaterialCheckboxRow(
        title = stringResource(R.string.theme_opt_interaction),
        checked = ui.interactionBehavior.value,
        onCheckedChange = { ui.interactionBehavior.value = it },
    )
    MaterialCheckboxRow(
        title = stringResource(R.string.theme_opt_module_display),
        checked = ui.moduleDisplay.value,
        onCheckedChange = { ui.moduleDisplay.value = it },
    )
}

// ---------------------------------------------------------------- row primitives

@Composable
private fun MiuixInfoLine(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
    )
}

@Composable
private fun OptionGroupLabel(text: String) {
    Text(
        text = text,
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 10.dp, bottom = 4.dp),
    )
}

@Composable
private fun MiuixOptionRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    nested: Boolean = false,
) {
    CheckboxPreference(
        title = title,
        checked = checked,
        onCheckedChange = onCheckedChange,
        checkboxLocation = CheckboxLocation.End,
        insideMargin = if (nested) {
            PaddingValues(start = 46.dp, end = 30.dp, top = 16.dp, bottom = 16.dp)
        } else {
            PaddingValues(horizontal = 30.dp, vertical = 16.dp)
        },
        holdDownState = checked,
    )
}

@Composable
private fun MaterialOptionGroupLabel(text: String) {
    MaterialText(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
    )
}

@Composable
private fun MaterialCheckboxRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
        Spacer(Modifier.width(8.dp))
        MaterialText(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}