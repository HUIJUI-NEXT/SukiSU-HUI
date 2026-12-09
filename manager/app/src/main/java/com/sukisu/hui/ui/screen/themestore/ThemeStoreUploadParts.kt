package com.sukisu.hui.ui.screen.themestore

import com.sukisu.hui.design.tokens.HuiSpacing
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon as MaterialIcon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text as MaterialText
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar as MaterialTopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.sukisu.hui.BuildConfig
import com.sukisu.hui.R
import com.sukisu.hui.data.model.AccountSession
import com.sukisu.hui.data.model.AccountThemeSummary
import com.sukisu.hui.data.repository.ThemeStoreRepository
import com.sukisu.hui.ui.component.material.ExpressiveDialog
import com.sukisu.hui.ui.component.material.TopBarBackButton
import com.sukisu.hui.ui.util.ThemePackageStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/* Extracted from ThemeStoreUploadScreen: state holder, effects, sections and row widgets. */

private val UploadUriSaver = Saver<Uri?, String>(
    save = { it?.toString().orEmpty() },
    restore = { value -> value.takeIf { it.isNotBlank() }?.let(Uri::parse) },
)

private val UploadUriListSaver = listSaver(
    save = { uris -> uris.map(Uri::toString) },
    restore = { values -> values.map(Uri::parse) },
)

/**
 * Mutable state of the theme upload form.
 *
 * The screen keeps the layout; every field that used to be a local rememberSaveable lives here.
 * Each property delegates to the state object built by [rememberUploadFormState], so the keys and
 * savers are the ones the screen always used. The submit rules live here as well, which is what
 * keeps the screen down to a scaffold plus four sections.
 */
@Stable
internal class UploadFormState(
    val editingId: String,
    private val selectedUpdateIdState: MutableState<String>,
    private val versionState: MutableState<String>,
    private val nameState: MutableState<String>,
    private val tagsState: MutableState<String>,
    private val licenseState: MutableState<String>,
    private val minManagerVersionState: MutableState<String>,
    private val descriptionState: MutableState<String>,
    private val changelogState: MutableState<String>,
    private val presetBusyState: MutableState<Boolean>,
    private val presetErrorState: MutableState<String?>,
    private val adaptiveBusyState: MutableState<Boolean>,
    private val packageLabelState: MutableState<String?>,
    private val packageAdaptiveState: MutableState<Boolean>,
    private val initialPackageAppliedState: MutableState<Boolean>,
    private val packageUriState: MutableState<Uri?>,
    private val previewUriState: MutableState<Uri?>,
    private val avatarUriState: MutableState<Uri?>,
    private val screenshotUrisState: MutableState<List<Uri>>,
    private val authorApplyOpenState: MutableState<Boolean>,
    private val authorApplyNoteState: MutableState<String>,
    private val authorApplyErrorState: MutableState<String?>,
) {
    var selectedUpdateId by selectedUpdateIdState
    var version by versionState
    var name by nameState
    var tags by tagsState
    var license by licenseState
    var minManagerVersion by minManagerVersionState
    var description by descriptionState
    var changelog by changelogState
    var presetBusy by presetBusyState
    var presetError by presetErrorState
    var adaptiveBusy by adaptiveBusyState
    var packageLabel by packageLabelState
    var packageAdaptive by packageAdaptiveState
    var initialPackageApplied by initialPackageAppliedState
    var packageUri by packageUriState
    var previewUri by previewUriState
    var avatarUri by avatarUriState
    var screenshotUris by screenshotUrisState
    var authorApplyOpen by authorApplyOpenState
    var authorApplyNote by authorApplyNoteState
    var authorApplyError by authorApplyErrorState

    fun toggleTag(tag: String) {
        tags = toggledThemeTag(tags, tag)
    }

    fun appendMention(mention: String) {
        val spacer = if (description.isBlank() || description.endsWith(" ")) "" else " "
        description += "$spacer$mention "
    }

    fun submitUpload(
        session: AccountSession?,
        submitting: Boolean,
        onSubmit: (ThemeStoreUploadInput) -> Unit,
    ) {
        if (submitting || session == null) return
        if (packageUri == null || previewUri == null) return
        if (needsAuthorApplication(session)) {
            authorApplyError = null
            authorApplyOpen = true
            return
        }
        onSubmit(uploadInput(session, ""))
    }

    fun confirmAuthorApplication(
        session: AccountSession?,
        onSubmit: (ThemeStoreUploadInput) -> Unit,
        onRequiredNote: (Int) -> String,
    ) {
        if (session == null) return
        if (packageUri == null || previewUri == null) return
        val minimum = authorApplyMinimum(session)
        val note = authorApplyNote.trim()
        if (note.length < minimum) {
            authorApplyError = onRequiredNote(minimum)
            return
        }
        authorApplyError = null
        authorApplyOpen = false
        onSubmit(uploadInput(session, note))
    }

    private fun uploadInput(session: AccountSession, applyNote: String): ThemeStoreUploadInput =
        ThemeStoreUploadInput(
            id = selectedUpdateId,
            version = version,
            name = name,
            author = session.user.displayName.ifBlank { session.user.username },
            authorId = "",
            authorApplyNote = applyNote,
            description = description,
            tags = tags,
            license = license,
            minManagerVersion = minManagerVersion,
            changelog = changelog,
            packageUri = requireNotNull(packageUri),
            previewUri = requireNotNull(previewUri),
            avatarUri = avatarUri,
            screenshotUris = screenshotUris,
        )
}

/** Builds the form state with the same save keys the screen used before the split. */
@Composable
internal fun rememberUploadFormState(editingTheme: AccountThemeSummary?): UploadFormState {
    val editingId = editingTheme?.id.orEmpty()
    val selectedUpdateIdState = rememberSaveable(editingId) { mutableStateOf(editingId) }
    val versionState = rememberSaveable(editingId) {
        mutableStateOf(editingTheme?.version?.plus(1)?.toString() ?: "1")
    }
    val nameState = rememberSaveable(editingId) { mutableStateOf(editingTheme?.name.orEmpty()) }
    val tagsState = rememberSaveable(editingId) {
        mutableStateOf(editingTheme?.tags?.joinToString(", ").orEmpty())
    }
    val licenseState = rememberSaveable(editingId) {
        mutableStateOf(editingTheme?.license?.takeIf { it.isNotBlank() } ?: "CC-BY-4.0")
    }
    val minManagerVersionState = rememberSaveable(editingId) {
        mutableStateOf(
            editingTheme?.minManagerVersion?.toString() ?: BuildConfig.VERSION_CODE.toString(),
        )
    }
    val descriptionState = rememberSaveable(editingId) {
        mutableStateOf(editingTheme?.description.orEmpty())
    }
    val changelogState = rememberSaveable(editingId) {
        mutableStateOf(editingTheme?.changelog.orEmpty())
    }
    val presetBusyState = remember { mutableStateOf(false) }
    val presetErrorState = remember { mutableStateOf<String?>(null) }
    val adaptiveBusyState = remember { mutableStateOf(false) }
    val packageLabelState = rememberSaveable(editingId) { mutableStateOf<String?>(null) }
    val packageAdaptiveState = rememberSaveable { mutableStateOf(false) }
    val initialPackageAppliedState = rememberSaveable { mutableStateOf(false) }
    val packageUriState = rememberSaveable(editingId, stateSaver = UploadUriSaver) {
        mutableStateOf(null)
    }
    val previewUriState = rememberSaveable(editingId, stateSaver = UploadUriSaver) {
        mutableStateOf(null)
    }
    val avatarUriState = rememberSaveable(editingId, stateSaver = UploadUriSaver) {
        mutableStateOf(null)
    }
    val screenshotUrisState = rememberSaveable(editingId, stateSaver = UploadUriListSaver) {
        mutableStateOf(emptyList<Uri>())
    }
    val authorApplyOpenState = rememberSaveable { mutableStateOf(false) }
    val authorApplyNoteState = rememberSaveable { mutableStateOf("") }
    val authorApplyErrorState = remember { mutableStateOf<String?>(null) }
    return remember(editingId) {
        UploadFormState(
            editingId = editingId,
            selectedUpdateIdState = selectedUpdateIdState,
            versionState = versionState,
            nameState = nameState,
            tagsState = tagsState,
            licenseState = licenseState,
            minManagerVersionState = minManagerVersionState,
            descriptionState = descriptionState,
            changelogState = changelogState,
            presetBusyState = presetBusyState,
            presetErrorState = presetErrorState,
            adaptiveBusyState = adaptiveBusyState,
            packageLabelState = packageLabelState,
            packageAdaptiveState = packageAdaptiveState,
            initialPackageAppliedState = initialPackageAppliedState,
            packageUriState = packageUriState,
            previewUriState = previewUriState,
            avatarUriState = avatarUriState,
            screenshotUrisState = screenshotUrisState,
            authorApplyOpenState = authorApplyOpenState,
            authorApplyNoteState = authorApplyNoteState,
            authorApplyErrorState = authorApplyErrorState,
        )
    }
}

/** Document pickers of the form; each launcher writes straight into [UploadFormState]. */
internal class UploadPickers(
    val pickPackage: () -> Unit,
    val pickPreview: () -> Unit,
    val pickAvatar: () -> Unit,
    val pickScreenshots: () -> Unit,
)

@Composable
internal fun rememberUploadPickers(form: UploadFormState): UploadPickers {
    val packagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        form.packageUri = it
        form.packageLabel = null
        form.presetError = null
    }
    val previewPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        form.previewUri = it
    }
    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        form.avatarUri = it
    }
    val screenshotPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents(),
    ) {
        form.screenshotUris = it.take(6)
    }
    return remember(packagePicker, previewPicker, avatarPicker, screenshotPicker) {
        UploadPickers(
            pickPackage = { packagePicker.launch(arrayOf("*/*")) },
            pickPreview = { previewPicker.launch(arrayOf("image/*")) },
            pickAvatar = { avatarPicker.launch(arrayOf("image/*")) },
            pickScreenshots = { screenshotPicker.launch("image/*") },
        )
    }
}

/** Package inspection, preset loading and edit prefill; pure side effects of the form. */
@Composable
internal fun UploadFormEffects(
    form: UploadFormState,
    initialAdaptiveTheme: Boolean,
    initialCurrentTheme: Boolean,
    editPrefill: ThemeStoreEditPrefill?,
    onExportCurrentPreset: suspend () -> File?,
    onLoadAdaptiveTheme: suspend () -> File?,
) {
    val context = LocalContext.current
    LaunchedEffect(form.packageUri) {
        val uri = form.packageUri
        form.packageAdaptive = false
        if (uri == null) {
            return@LaunchedEffect
        }
        val data = withContext(Dispatchers.IO) {
            ThemePackageStorage.inspect(context, uri).getOrNull()
        } ?: return@LaunchedEffect
        form.packageAdaptive = data.adaptive == true
        val values = form.tags.split(Regex("[,，\n]"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()
        if (form.packageAdaptive) {
            val hasAdaptive = values.any {
                canonicalThemeTag(it) == ThemePackageStorage.ADAPTIVE_TAG
            }
            if (!hasAdaptive) {
                if (values.size >= 10) values.removeAt(values.lastIndex)
                values.add(0, ThemePackageStorage.ADAPTIVE_TAG)
                form.tags = values.joinToString(", ")
            }
        } else if (values.any { canonicalThemeTag(it) == ThemePackageStorage.ADAPTIVE_TAG }) {
            // Drop the tag that the previous adaptive package added automatically.
            values.removeAll { canonicalThemeTag(it) == ThemePackageStorage.ADAPTIVE_TAG }
            form.tags = values.joinToString(", ")
        }
    }

    val presetName = stringResource(R.string.theme_store_upload_current_preset)
    val adaptivePresetName = stringResource(R.string.theme_store_upload_adaptive_preset)
    LaunchedEffect(initialAdaptiveTheme, form.initialPackageApplied) {
        if (!initialAdaptiveTheme || form.initialPackageApplied) return@LaunchedEffect
        form.adaptiveBusy = true
        val file = runCatching { onLoadAdaptiveTheme() }.getOrNull()
        form.adaptiveBusy = false
        if (file == null) {
            form.presetError = context.getString(R.string.theme_store_upload_adaptive_missing)
            return@LaunchedEffect
        }
        form.initialPackageApplied = true
        form.packageUri = Uri.fromFile(file)
        form.packageLabel = adaptivePresetName
    }
    LaunchedEffect(initialCurrentTheme, form.initialPackageApplied) {
        if (!initialCurrentTheme || form.initialPackageApplied) return@LaunchedEffect
        form.presetBusy = true
        val file = runCatching { onExportCurrentPreset() }.getOrNull()
        form.presetBusy = false
        if (file == null) {
            form.presetError = context.getString(R.string.theme_store_upload_preset_failed)
            return@LaunchedEffect
        }
        form.initialPackageApplied = true
        form.packageUri = Uri.fromFile(file)
        form.packageLabel = presetName
    }
    // Editing starts from the files that are already published; the pickers only
    // need to be touched when something actually changes.
    LaunchedEffect(editPrefill, form.editingId) {
        val prefill = editPrefill ?: return@LaunchedEffect
        if (prefill.loading || prefill.themeId != form.editingId) return@LaunchedEffect
        prefill.packageUri?.let { form.packageUri = it }
        prefill.previewUri?.let { form.previewUri = it }
        prefill.avatarUri?.let { form.avatarUri = it }
        if (prefill.screenshotUris.isNotEmpty()) form.screenshotUris = prefill.screenshotUris
    }
}

/** A submission creates the author licence when the account has none yet. */
internal fun needsAuthorApplication(session: AccountSession): Boolean =
    session.authors.none { it.status == "pending" || it.status == "active" } &&
        session.activeAuthor == null

/** Re-applying after a revoked or retired licence needs a longer reason. */
internal fun authorApplyMinimum(session: AccountSession): Int =
    if (session.authors.any { it.status == "revoked" || it.status == "retired" }) 10 else 5

/** Splits the comma separated tag field the way the chip row and the package sweep expect. */
internal fun splitThemeTags(raw: String): List<String> =
    raw.split(Regex("[,，\n]")).map { it.trim() }.filter { it.isNotEmpty() }

/** Adds the tag, or drops it when the same canonical tag is already selected. */
internal fun toggledThemeTag(tags: String, tag: String): String {
    val values = splitThemeTags(tags).toMutableList()
    val canonical = canonicalThemeTag(tag)
    val existing = values.indexOfFirst { canonicalThemeTag(it) == canonical }
    if (existing >= 0) {
        values.removeAt(existing)
    } else if (values.size < 10) {
        values.add(tag)
    }
    return values.joinToString(", ")
}

private fun queryDisplayName(context: Context, uri: Uri): String {
    val queried = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
    return queried?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringAfterLast('/').orEmpty()
}

@Composable
internal fun UploadTopBar(
    editing: Boolean,
    source: ThemeStoreSource,
    containerColor: Color,
    onBack: () -> Unit,
) {
    MaterialTopAppBar(
        navigationIcon = { TopBarBackButton(onClick = onBack) },
        title = {
            MaterialText(
                text = stringResource(
                    if (editing) R.string.theme_store_edit_title
                    else R.string.theme_store_upload_title,
                ),
            )
        },
        subtitle = {
            MaterialText(
                text = stringResource(
                    R.string.theme_store_upload_target_source,
                    source.displayName(),
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = containerColor,
            scrolledContainerColor = containerColor,
        ),
        windowInsets = WindowInsets.safeDrawing.only(
            WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
        ),
    )
}

@Composable
internal fun UploadBasicSection(
    form: UploadFormState,
    editingTheme: AccountThemeSummary?,
    editPrefill: ThemeStoreEditPrefill?,
    themeId: String,
    optionsLoading: Boolean,
    optionsError: String?,
    submitting: Boolean,
) {
    ThemeStoreSectionCard(
        title = stringResource(R.string.theme_store_upload_section_basic),
        icon = Icons.Rounded.Description,
    ) {
        UploadTextField(
            value = themeId,
            onValueChange = {},
            label = stringResource(R.string.theme_store_upload_id),
            enabled = false,
        )
        when {
            editingTheme != null -> {
                UploadHint(stringResource(R.string.theme_store_edit_id_hint))
                when {
                    editPrefill?.loading == true -> UploadHint(
                        stringResource(R.string.theme_store_edit_prefill_loading),
                    )

                    !editPrefill?.error.isNullOrBlank() -> UploadHint(
                        editPrefill.error,
                        isError = true,
                    )
                }
            }

            optionsLoading -> UploadHint(
                stringResource(R.string.theme_store_upload_id_loading),
            )

            !optionsError.isNullOrBlank() -> UploadHint(
                stringResource(R.string.theme_store_upload_id_error, optionsError),
            )

            else -> UploadHint(
                stringResource(
                    if (themeId.isBlank()) {
                        R.string.theme_store_upload_id_pending
                    } else {
                        R.string.theme_store_upload_id_hint
                    },
                ),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap)) {
            UploadTextField(
                value = form.version,
                onValueChange = { form.version = it },
                label = stringResource(R.string.theme_store_upload_version),
                enabled = !submitting,
                keyboardType = KeyboardType.Number,
                modifier = Modifier.weight(1f),
            )
            UploadTextField(
                value = form.minManagerVersion,
                onValueChange = { form.minManagerVersion = it },
                label = stringResource(R.string.theme_store_upload_min_manager),
                enabled = !submitting,
                keyboardType = KeyboardType.Number,
                modifier = Modifier.weight(1f),
            )
        }
        UploadTextField(
            value = form.name,
            onValueChange = { form.name = it },
            label = stringResource(R.string.theme_store_upload_name),
            enabled = !submitting,
        )
        UploadTextField(
            value = form.tags,
            onValueChange = { form.tags = it },
            label = stringResource(R.string.theme_store_upload_tags),
            enabled = !submitting,
        )
        UploadTagChips(form = form, submitting = submitting)
        UploadLicenseChips(form = form, submitting = submitting)
    }
}

@Composable
internal fun UploadTagChips(form: UploadFormState, submitting: Boolean) {
    val tagValues = splitThemeTags(form.tags)
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
    ) {
        listOf(
            ThemePackageStorage.ADAPTIVE_TAG,
            R18_TAG,
            "light",
            "dark",
            "pink",
            "cute",
            "minimal",
            "gradient",
            "anime",
            "blue",
            "purple",
            "green",
        )
            .forEach { tag ->
                FilterChip(
                    selected = tagValues.any {
                        canonicalThemeTag(it) == canonicalThemeTag(tag)
                    },
                    onClick = { form.toggleTag(tag) },
                    enabled = !submitting,
                    label = { MaterialText(themeTagLabel(tag)) },
                    shapes = FilterChipDefaults.shapes(),
                )
            }
    }
}

@Composable
internal fun UploadLicenseChips(form: UploadFormState, submitting: Boolean) {
    MaterialText(
        stringResource(R.string.theme_store_upload_license),
        style = MaterialTheme.typography.labelLarge,
    )
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
    ) {
        listOf(
            "CC-BY-4.0",
            "CC-BY-SA-4.0",
            "CC-BY-NC-4.0",
            "CC-BY-NC-SA-4.0",
            "CC0-1.0",
            "MIT",
            "Apache-2.0",
            "GPL-3.0",
            "All Rights Reserved",
            "",
        ).forEach { option ->
            FilterChip(
                selected = form.license == option,
                onClick = { form.license = option },
                enabled = !submitting,
                label = {
                    MaterialText(
                        option.ifBlank {
                            stringResource(R.string.theme_store_license_unspecified)
                        },
                    )
                },
                shapes = FilterChipDefaults.shapes(),
            )
        }
    }
}

@Composable
internal fun UploadAuthorSection(
    form: UploadFormState,
    accountSession: AccountSession?,
    authorToken: String,
    submitting: Boolean,
    onLogin: () -> Unit,
    onPickAvatar: () -> Unit,
) {
    val context = LocalContext.current
    val noFile = stringResource(R.string.theme_store_upload_no_file)
    val avatarName = remember(form.avatarUri) {
        form.avatarUri?.let { queryDisplayName(context, it) } ?: noFile
    }
    val authorAvatarUrl = remember(
        accountSession?.baseUrl,
        accountSession?.activeAuthor?.avatarPath,
    ) {
        val base = accountSession?.baseUrl.orEmpty()
        val path = accountSession?.activeAuthor?.avatarPath.orEmpty()
        if (base.isBlank() || path.isBlank()) {
            null
        } else {
            ThemeStoreRepository.assetUrl(base, path)
        }
    }
    ThemeStoreSectionCard(
        title = stringResource(R.string.theme_store_upload_section_author),
        icon = Icons.Rounded.Person,
    ) {
        UploadHint(
            stringResource(R.string.theme_store_upload_source_preference_hint),
        )
        if (accountSession == null) {
            ThemeStoreInlineNotice(
                text = stringResource(R.string.theme_store_upload_login_required),
                isError = true,
            )
            Button(
                onClick = onLogin,
                modifier = Modifier.fillMaxWidth(),
                shapes = ButtonDefaults.shapes(),
            ) {
                MaterialText(stringResource(R.string.theme_store_upload_relogin))
            }
        } else {
            UploadTextField(
                value = accountSession.user.displayName.ifBlank { accountSession.user.username },
                onValueChange = {},
                label = stringResource(R.string.theme_store_upload_author),
                enabled = false,
            )
            val activeAuthor = accountSession.activeAuthor
            val pendingAuthor = accountSession.authors.any {
                it.status == "pending"
            }
            UploadHint(
                when {
                    activeAuthor != null -> stringResource(
                        R.string.theme_store_upload_author_active,
                        accountSession.user.username,
                        activeAuthor.displayName ?: accountSession.user.displayName,
                    )

                    pendingAuthor -> stringResource(
                        R.string.theme_store_upload_author_pending,
                        accountSession.user.username,
                    )

                    else -> stringResource(
                        R.string.theme_store_upload_author_new,
                        accountSession.user.username,
                    )
                },
            )
            if (authorAvatarUrl != null) {
                UploadAuthorAvatar(url = authorAvatarUrl, token = authorToken)
            } else {
                UploadPickerRow(
                    icon = Icons.Rounded.Person,
                    label = stringResource(R.string.theme_store_upload_avatar),
                    value = avatarName,
                    enabled = !submitting,
                    thumbnail = form.avatarUri,
                    thumbnailShape = CircleShape,
                    onClick = onPickAvatar,
                )
                UploadHint(stringResource(R.string.theme_store_upload_avatar_hint))
            }
        }
    }
}

@Composable
internal fun UploadAboutSection(form: UploadFormState, submitting: Boolean) {
    ThemeStoreSectionCard(
        title = stringResource(R.string.theme_store_upload_section_about),
        icon = Icons.AutoMirrored.Rounded.Article,
    ) {
        UploadTextField(
            value = form.description,
            onValueChange = { form.description = it },
            label = stringResource(R.string.theme_store_upload_description),
            enabled = !submitting,
            singleLine = false,
            minLines = 4,
        )
        UploadHint(stringResource(R.string.theme_store_upload_markdown_hint))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        ) {
            listOf(
                "GitHub" to "yourname@github",
                "Gitee" to "yourname@gitee",
                "Bilibili" to "yourname@bilibili",
                "Coolapk" to "yourname@coolapk",
                "Telegram" to "yourname@telegram",
                "Weibo" to "yourname@weibo",
                "Xiaohongshu" to "yourname@xiaohongshu",
                "XDA" to "yourname@xda",
                "YouTube" to "yourname@youtube",
                "Afdian" to "yourname@afdian",
            ).forEach { (label, mention) ->
                AssistChip(
                    onClick = { form.appendMention(mention) },
                    label = { MaterialText(label) },
                    enabled = !submitting,
                    shape = MaterialTheme.shapes.small,
                )
            }
        }
        UploadTextField(
            value = form.changelog,
            onValueChange = { form.changelog = it },
            label = stringResource(R.string.theme_store_upload_changelog),
            enabled = !submitting,
            singleLine = false,
            minLines = 3,
        )
        UploadHint(stringResource(R.string.theme_store_upload_markdown_hint_short))
    }
}

@Composable
internal fun UploadFilesSection(
    form: UploadFormState,
    submitting: Boolean,
    pickers: UploadPickers,
    onExportCurrentPreset: suspend () -> File?,
    onLoadAdaptiveTheme: suspend () -> File?,
) {
    val context = LocalContext.current
    val noFile = stringResource(R.string.theme_store_upload_no_file)
    val pickedPackageName = remember(form.packageUri) {
        form.packageUri?.let { queryDisplayName(context, it) } ?: noFile
    }
    val packageName = form.packageLabel ?: pickedPackageName
    val previewName = remember(form.previewUri) {
        form.previewUri?.let { queryDisplayName(context, it) } ?: noFile
    }
    val screenshotSummary = if (form.screenshotUris.isEmpty()) {
        noFile
    } else {
        stringResource(
            R.string.theme_store_upload_screenshot_count,
            form.screenshotUris.size,
        )
    }
    ThemeStoreSectionCard(
        title = stringResource(R.string.theme_store_upload_section_files),
        icon = Icons.Rounded.Folder,
    ) {
        UploadPickerRow(
            icon = Icons.Rounded.Folder,
            label = stringResource(R.string.theme_store_upload_package),
            value = packageName,
            enabled = !submitting,
            onClick = pickers.pickPackage,
        )
        if (form.packageAdaptive) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HuiSpacing.s),
            ) {
                AdaptiveThemeBadge()
                MaterialText(
                    text = stringResource(R.string.theme_adaptive_upload_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        UploadPresetButtons(
            form = form,
            submitting = submitting,
            onExportCurrentPreset = onExportCurrentPreset,
            onLoadAdaptiveTheme = onLoadAdaptiveTheme,
        )
        UploadPreviewPickers(
            form = form,
            submitting = submitting,
            previewName = previewName,
            screenshotSummary = screenshotSummary,
            pickers = pickers,
        )
    }
}

@Composable
internal fun UploadPresetButtons(
    form: UploadFormState,
    submitting: Boolean,
    onExportCurrentPreset: suspend () -> File?,
    onLoadAdaptiveTheme: suspend () -> File?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val presetName = stringResource(R.string.theme_store_upload_current_preset)
    val adaptivePresetName = stringResource(R.string.theme_store_upload_adaptive_preset)
    FilledTonalButton(
        onClick = {
            scope.launch {
                form.presetBusy = true
                form.presetError = null
                val file = runCatching { onExportCurrentPreset() }.getOrNull()
                if (file != null) {
                    form.packageUri = Uri.fromFile(file)
                    form.packageLabel = presetName
                } else {
                    form.presetError = context.getString(R.string.theme_store_upload_preset_failed)
                }
                form.presetBusy = false
            }
        },
        enabled = !submitting && !form.presetBusy && !form.adaptiveBusy,
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        MaterialIcon(
            imageVector = Icons.Rounded.Phone,
            contentDescription = null,
        )
        MaterialText(
            text = stringResource(
                if (form.presetBusy) R.string.theme_store_upload_generating
                else R.string.theme_store_upload_use_current,
            ),
            modifier = Modifier.padding(start = 8.dp),
        )
    }
    Spacer(Modifier.height(4.dp))
    FilledTonalButton(
        onClick = {
            scope.launch {
                form.adaptiveBusy = true
                form.presetError = null
                val file = runCatching { onLoadAdaptiveTheme() }.getOrNull()
                if (file != null) {
                    form.packageUri = Uri.fromFile(file)
                    form.packageLabel = adaptivePresetName
                } else {
                    form.presetError = context.getString(
                        R.string.theme_store_upload_adaptive_missing,
                    )
                }
                form.adaptiveBusy = false
            }
        },
        enabled = !submitting && !form.adaptiveBusy && !form.presetBusy,
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        MaterialIcon(
            imageVector = Icons.Rounded.AutoAwesome,
            contentDescription = null,
        )
        MaterialText(
            text = stringResource(
                if (form.adaptiveBusy) R.string.theme_store_upload_generating
                else R.string.theme_store_upload_use_adaptive,
            ),
            modifier = Modifier.padding(start = 8.dp),
        )
    }
    UploadHint(stringResource(R.string.theme_store_upload_adaptive_hint))
    UploadHint(stringResource(R.string.theme_store_upload_current_hint))
    if (form.presetError != null) {
        ThemeStoreInlineNotice(
            text = form.presetError.orEmpty(),
            isError = true,
        )
    }
}

@Composable
internal fun UploadPreviewPickers(
    form: UploadFormState,
    submitting: Boolean,
    previewName: String,
    screenshotSummary: String,
    pickers: UploadPickers,
) {
    UploadPickerRow(
        icon = Icons.Rounded.Image,
        label = stringResource(R.string.theme_store_upload_preview),
        value = previewName,
        enabled = !submitting,
        thumbnail = form.previewUri,
        onClick = pickers.pickPreview,
    )
    UploadPickerRow(
        icon = Icons.Rounded.PhotoLibrary,
        label = stringResource(R.string.theme_store_upload_screenshots),
        value = screenshotSummary,
        enabled = !submitting,
        onClick = pickers.pickScreenshots,
    )
    if (form.packageUri == null || form.previewUri == null) {
        ThemeStoreInlineNotice(
            text = stringResource(R.string.theme_store_upload_files_required),
            isError = true,
        )
    }
}

@Composable
internal fun UploadAuthorApplyDialog(
    form: UploadFormState,
    accountSession: AccountSession?,
    submitting: Boolean,
    onConfirm: () -> Unit,
) {
    val reapply = accountSession?.authors?.any {
        it.status == "revoked" || it.status == "retired"
    } == true
    val minimum = if (reapply) 10 else 5
    ExpressiveDialog(
        onDismissRequest = {
            if (!submitting) {
                form.authorApplyOpen = false
                form.authorApplyError = null
            }
        },
        icon = {
            MaterialIcon(
                imageVector = Icons.Rounded.Person,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            MaterialText(stringResource(R.string.theme_store_upload_author_apply_title))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MaterialText(
                    text = stringResource(
                        if (reapply) {
                            R.string.theme_store_upload_author_apply_hint_reapply
                        } else {
                            R.string.theme_store_upload_author_apply_hint
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = form.authorApplyNote,
                    onValueChange = {
                        form.authorApplyNote = it.take(500)
                        form.authorApplyError = null
                    },
                    label = {
                        MaterialText(stringResource(R.string.theme_store_upload_author_apply_note))
                    },
                    placeholder = {
                        MaterialText(
                            stringResource(
                                R.string.theme_store_upload_author_apply_note_hint,
                                minimum,
                            ),
                        )
                    },
                    minLines = 3,
                    maxLines = 6,
                    isError = form.authorApplyError != null,
                    supportingText = if (form.authorApplyError != null) {
                        { MaterialText(form.authorApplyError.orEmpty()) }
                    } else {
                        null
                    },
                    enabled = !submitting,
                    modifier = Modifier.fillMaxWidth(),
                )
                MaterialText(
                    text = stringResource(
                        R.string.theme_store_upload_author_apply_count,
                        form.authorApplyNote.length,
                        500,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    form.authorApplyOpen = false
                    form.authorApplyError = null
                },
                enabled = !submitting,
                shapes = ButtonDefaults.shapes(),
            ) {
                MaterialText(stringResource(R.string.theme_store_upload_author_apply_cancel))
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !submitting,
                shapes = ButtonDefaults.shapes(),
            ) {
                if (submitting) {
                    CircularWavyProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        stroke = Stroke(width = 2f),
                    )
                } else {
                    MaterialText(stringResource(R.string.theme_store_upload_submit))
                }
            }
        },
    )
}

/** Row widgets shared by the upload screen and its sections. */
@Composable
internal fun UploadTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = true,
    minLines: Int = 1,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { MaterialText(label) },
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        singleLine = singleLine,
        minLines = minLines,
        shape = MaterialTheme.shapes.large,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        textStyle = MaterialTheme.typography.bodyLarge,
    )
}

@Composable
internal fun UploadAuthorAvatar(url: String, token: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = themeImageRequest(LocalContext.current, url, token),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                MaterialText(
                    text = stringResource(R.string.theme_store_upload_avatar),
                    style = MaterialTheme.typography.labelLarge,
                )
                MaterialText(
                    text = stringResource(R.string.theme_store_upload_avatar_existing),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun UploadPickerRow(
    icon: ImageVector,
    label: String,
    value: String,
    enabled: Boolean,
    onClick: () -> Unit,
    thumbnail: Uri? = null,
    thumbnailShape: Shape = MaterialTheme.shapes.small,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (thumbnail != null) {
                AsyncImage(
                    model = thumbnail,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(thumbnailShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(thumbnailShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow),
                    contentAlignment = Alignment.Center,
                ) {
                    MaterialIcon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                MaterialText(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                )
                MaterialText(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            MaterialIcon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
internal fun UploadHint(text: String, isError: Boolean = false) {
    MaterialText(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = if (isError) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
    )
}

