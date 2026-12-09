package com.sukisu.hui.ui.screen.themestore

import com.sukisu.hui.design.tokens.HuiSpacing
import android.annotation.SuppressLint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sukisu.hui.R
import com.sukisu.hui.data.model.AccountSession
import com.sukisu.hui.data.model.AccountThemeSummary
import com.sukisu.hui.ui.component.material.ExpressiveScaffold
import java.io.File
import kotlin.math.roundToInt

/**
 * Full-page theme submission form. Kept inside the theme store screen rather than a navigation
 * destination so the shared view model keeps the submission progress and errors.
 *
 * The form state lives in [UploadFormState]; the sections and the author dialog live in
 * ThemeStoreUploadParts.kt. This file decides layout order and what a submit click means.
 */
@SuppressLint("LocalContextGetResourceValueCall")
@Composable
internal fun ThemeStoreUploadScreen(
    source: ThemeStoreSource,
    accountSession: AccountSession?,
    autoThemeId: String?,
    editingTheme: AccountThemeSummary?,
    editPrefill: ThemeStoreEditPrefill? = null,
    initialAdaptiveTheme: Boolean = false,
    initialCurrentTheme: Boolean = false,
    optionsLoading: Boolean,
    optionsError: String?,
    uploadPhase: ThemeStoreUploadPhase,
    uploadProgress: Float,
    uploadTransferredBytes: Long,
    uploadTotalBytes: Long,
    uploadSpeedBytesPerSecond: Long,
    uploadEtaSeconds: Long?,
    submitting: Boolean,
    errorText: String?,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    onSubmit: (ThemeStoreUploadInput) -> Unit,
    onExportCurrentPreset: suspend () -> File?,
    onLoadAdaptiveTheme: suspend () -> File?,
) {
    val form = rememberUploadFormState(editingTheme)
    val context = LocalContext.current
    val pickers = rememberUploadPickers(form)

    UploadFormEffects(
        form = form, initialAdaptiveTheme = initialAdaptiveTheme,
        initialCurrentTheme = initialCurrentTheme, editPrefill = editPrefill,
        onExportCurrentPreset = onExportCurrentPreset,
        onLoadAdaptiveTheme = onLoadAdaptiveTheme,
    )

    val versionValue = form.version.trim().toIntOrNull()
    val canSubmit = !submitting && accountSession != null && form.name.isNotBlank() &&
        form.packageUri != null && form.previewUri != null && versionValue != null &&
        versionValue >= 1

    fun submit() = form.submitUpload(accountSession, submitting, onSubmit)

    fun confirmAuthorApplication() =
        form.confirmAuthorApplication(accountSession, onSubmit) { minimum ->
            context.getString(R.string.theme_store_upload_author_apply_required, minimum)
        }

    val pageContainer = MaterialTheme.colorScheme.surface
    ExpressiveScaffold(
        modifier = Modifier.imePadding(),
        containerColor = pageContainer,
        topBar = {
            UploadTopBar(
                editing = editingTheme != null,
                source = source,
                containerColor = pageContainer,
                onBack = onBack,
            )
        },
        bottomBar = {
            UploadSubmitBar(
                submitting = submitting, phase = uploadPhase,
                progress = uploadProgress, transferredBytes = uploadTransferredBytes,
                totalBytes = uploadTotalBytes, speedBytesPerSecond = uploadSpeedBytesPerSecond,
                etaSeconds = uploadEtaSeconds, canSubmit = canSubmit,
                errorText = errorText, onSubmit = ::submit,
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
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.cardGap),
        ) {
            item(key = "basic") {
                UploadBasicSection(
                    form = form, editingTheme = editingTheme, editPrefill = editPrefill,
                    themeId = form.selectedUpdateId.ifBlank { autoThemeId.orEmpty() },
                    optionsLoading = optionsLoading, optionsError = optionsError,
                    submitting = submitting,
                )
            }
            item(key = "author") {
                UploadAuthorSection(
                    form = form, accountSession = accountSession, authorToken = source.token,
                    submitting = submitting, onLogin = onLogin, onPickAvatar = pickers.pickAvatar,
                )
            }
            item(key = "about") {
                UploadAboutSection(form = form, submitting = submitting)
            }
            item(key = "files") {
                UploadFilesSection(
                    form = form, submitting = submitting, pickers = pickers,
                    onExportCurrentPreset = onExportCurrentPreset,
                    onLoadAdaptiveTheme = onLoadAdaptiveTheme,
                )
            }
        }
    }

    if (form.authorApplyOpen) {
        UploadAuthorApplyDialog(
            form = form, accountSession = accountSession,
            submitting = submitting, onConfirm = ::confirmAuthorApplication,
        )
    }
}

@Composable
private fun UploadSubmitProgress(
    submitting: Boolean,
    phase: ThemeStoreUploadPhase,
    progress: Float,
    transferredBytes: Long,
    totalBytes: Long,
    speedBytesPerSecond: Long,
    etaSeconds: Long?,
) {
    if (submitting) {
        when (phase) {
            ThemeStoreUploadPhase.PREPARING,
            ThemeStoreUploadPhase.VERIFYING -> {
                LinearWavyProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                )
                UploadHint(
                    stringResource(
                        if (phase == ThemeStoreUploadPhase.PREPARING) {
                            R.string.theme_store_upload_phase_preparing
                        } else {
                            R.string.theme_store_upload_phase_verifying
                        },
                    ),
                )
            }

            ThemeStoreUploadPhase.UPLOADING -> {
                LinearWavyProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    MaterialText(
                        text = stringResource(
                            R.string.theme_store_upload_phase_uploading,
                            (progress.coerceIn(0f, 1f) * 100).roundToInt(),
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ThemeStoreSpeedBadge(speedBytesPerSecond)
                }
                if (totalBytes > 0L) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        MaterialText(
                            text = stringResource(
                                R.string.theme_store_transfer_bytes,
                                formatTransferBytes(transferredBytes),
                                formatTransferBytes(totalBytes),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        etaSeconds?.let { eta ->
                            MaterialText(
                                text = stringResource(
                                    R.string.theme_store_transfer_eta,
                                    formatTransferEta(eta),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            else -> Unit
        }
    }
}

@Composable
private fun UploadSubmitBar(
    submitting: Boolean,
    phase: ThemeStoreUploadPhase,
    progress: Float,
    transferredBytes: Long,
    totalBytes: Long,
    speedBytesPerSecond: Long,
    etaSeconds: Long?,
    canSubmit: Boolean,
    errorText: String?,
    onSubmit: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        )
        Column(
            modifier = Modifier
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(HuiSpacing.s),
        ) {
            UploadSubmitProgress(
                submitting = submitting,
                phase = phase,
                progress = progress,
                transferredBytes = transferredBytes,
                totalBytes = totalBytes,
                speedBytesPerSecond = speedBytesPerSecond,
                etaSeconds = etaSeconds,
            )
            when {
                !errorText.isNullOrBlank() -> ThemeStoreInlineNotice(
                    text = errorText,
                    isError = true,
                )
                !submitting && !canSubmit -> UploadHint(
                    stringResource(R.string.theme_store_upload_incomplete),
                )
            }
            Button(
                onClick = onSubmit,
                enabled = canSubmit || submitting,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shapes = ButtonDefaults.shapes(),
            ) {
                if (submitting) {
                    CircularWavyProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        trackColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.24f),
                        stroke = Stroke(width = 2f),
                    )
                    Spacer(Modifier.width(8.dp))
                    MaterialText(stringResource(R.string.theme_store_upload_submitting_short))
                } else {
                    MaterialText(stringResource(R.string.theme_store_upload_submit))
                }
            }
        }
    }
}
