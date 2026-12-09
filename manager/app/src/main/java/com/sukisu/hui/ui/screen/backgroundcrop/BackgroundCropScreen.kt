package com.sukisu.hui.ui.screen.backgroundcrop

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sukisu.hui.R
import com.sukisu.hui.ui.LocalUiMode
import com.sukisu.hui.ui.UiMode
import com.sukisu.hui.ui.navigation3.LocalNavigator
import com.sukisu.hui.ui.navigation3.Navigator
import com.sukisu.hui.ui.util.ImageStorage
import com.sukisu.hui.ui.util.ExternalCropper
import com.sukisu.hui.ui.viewmodel.SettingsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class BackgroundCropRatio {
    SCREEN,
    SQUARE,
    PORTRAIT_THREE_FOUR,
    LANDSCAPE_FOUR_THREE,
    PORTRAIT_NINE_SIXTEEN,
    LANDSCAPE_SIXTEEN_NINE,
}

fun BackgroundCropRatio.aspectPair(screenWidth: Int, screenHeight: Int): Pair<Int, Int> = when (this) {
    BackgroundCropRatio.SCREEN -> screenWidth.coerceAtLeast(1) to screenHeight.coerceAtLeast(1)
    BackgroundCropRatio.SQUARE -> 1 to 1
    BackgroundCropRatio.PORTRAIT_THREE_FOUR -> 3 to 4
    BackgroundCropRatio.LANDSCAPE_FOUR_THREE -> 4 to 3
    BackgroundCropRatio.PORTRAIT_NINE_SIXTEEN -> 9 to 16
    BackgroundCropRatio.LANDSCAPE_SIXTEEN_NINE -> 16 to 9
}

@Composable
fun BackgroundCropRatio.label(): String = when (this) {
    BackgroundCropRatio.SCREEN -> stringResource(R.string.background_crop_ratio_screen)
    BackgroundCropRatio.SQUARE -> "1:1"
    BackgroundCropRatio.PORTRAIT_THREE_FOUR -> "3:4"
    BackgroundCropRatio.LANDSCAPE_FOUR_THREE -> "4:3"
    BackgroundCropRatio.PORTRAIT_NINE_SIXTEEN -> "9:16"
    BackgroundCropRatio.LANDSCAPE_SIXTEEN_NINE -> "16:9"
}

data class BackgroundCropUiState(
    val bitmap: Bitmap?,
    val loading: Boolean,
    val saving: Boolean,
    val selectedRatio: BackgroundCropRatio,
    val aspectRatio: Float,
    val galleryCropAvailable: Boolean,
)

data class BackgroundCropActions(
    val onClose: () -> Unit,
    val onConfirm: () -> Unit,
    val onUseOriginal: () -> Unit,
    val onCropWithGallery: () -> Unit,
    val onSelectRatio: (BackgroundCropRatio) -> Unit,
    val onRotate: () -> Unit,
    val onReset: () -> Unit,
)

@Composable
fun BackgroundCropScreen(sourcePath: String) {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val viewModel = viewModel<SettingsViewModel>()
    val scope = rememberCoroutineScope()
    val controller = rememberCropController()
    val windowSize = LocalWindowInfo.current.containerSize

    val screenWidth = windowSize.width.takeIf { it > 0 } ?: 9
    val screenHeight = windowSize.height.takeIf { it > 0 } ?: 20

    var bitmap by remember(sourcePath) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(sourcePath) { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var ratioName by rememberSaveable(sourcePath) {
        mutableStateOf(BackgroundCropRatio.SCREEN.name)
    }

    val selectedRatio = remember(ratioName) {
        runCatching { BackgroundCropRatio.valueOf(ratioName) }
            .getOrDefault(BackgroundCropRatio.SCREEN)
    }
    val (aspectX, aspectY) = selectedRatio.aspectPair(screenWidth, screenHeight)
    val viewportAspect = aspectX.toFloat() / aspectY.toFloat()
    val galleryCropAvailable = remember(context) { ExternalCropper.isAvailable(context) }
    val lowRam = remember(context) {
        (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true
    }

    BackHandler(enabled = saving) {}

    DisposableEffect(sourcePath) {
        onDispose { ImageStorage.discardStaged(sourcePath) }
    }

    LaunchedEffect(sourcePath) {
        val loaded = withContext(Dispatchers.IO) { loadCropSource(File(sourcePath), lowRam) }
        loading = false
        if (loaded == null) {
            showCropFailure(context)
            navigator.pop()
        } else {
            bitmap = loaded
        }
    }

    val actions = rememberCropActions(
        context = context,
        viewModel = viewModel,
        navigator = navigator,
        scope = scope,
        controller = controller,
        sourcePath = sourcePath,
        bitmap = bitmap,
        saving = saving,
        onSavingChange = { saving = it },
        aspectX = aspectX,
        aspectY = aspectY,
        galleryCropAvailable = galleryCropAvailable,
        lowRam = lowRam,
        onRatioSelect = { ratio ->
            if (ratio != selectedRatio) {
                ratioName = ratio.name
                controller.resetTransform()
            }
        },
        onReset = {
            ratioName = BackgroundCropRatio.SCREEN.name
            controller.resetAll()
        },
    )

    val state = BackgroundCropUiState(
        bitmap = bitmap,
        loading = loading,
        saving = saving,
        selectedRatio = selectedRatio,
        aspectRatio = viewportAspect,
        galleryCropAvailable = galleryCropAvailable,
    )

    when (LocalUiMode.current) {
        UiMode.Miuix -> BackgroundCropScreenMiuix(state, actions, controller)
        UiMode.Material -> BackgroundCropScreenMaterial(state, actions, controller)
    }
}

/**
 * Wires the crop actions. Every handler is a pure call into the screen state: the guard flags and
 * the coroutine scope come from [BackgroundCropScreen], so nothing here decides anything else.
 */
@Composable
private fun rememberCropActions(
    context: Context,
    viewModel: SettingsViewModel,
    navigator: Navigator,
    scope: CoroutineScope,
    controller: CropController,
    sourcePath: String,
    bitmap: Bitmap?,
    saving: Boolean,
    onSavingChange: (Boolean) -> Unit,
    aspectX: Int,
    aspectY: Int,
    galleryCropAvailable: Boolean,
    lowRam: Boolean,
    onRatioSelect: (BackgroundCropRatio) -> Unit,
    onReset: () -> Unit,
): BackgroundCropActions {
    var pendingOutputPath by remember { mutableStateOf<String?>(null) }

    fun finishWithOutput(output: File) {
        onSavingChange(true)
        scope.launch {
            if (viewModel.finishBackgroundCrop(context, output, sourcePath)) {
                navigator.pop()
            } else {
                output.delete()
                showCropFailure(context)
                onSavingChange(false)
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val outputPath = pendingOutputPath
        pendingOutputPath = null
        if (outputPath != null) {
            completeGalleryCrop(
                context = context,
                viewModel = viewModel,
                result = result,
                output = File(outputPath),
                sourcePath = sourcePath,
                navigator = navigator,
                scope = scope,
                onSavingChange = onSavingChange,
            )
        }
    }

    val onConfirm: () -> Unit = {
        val current = bitmap
        val viewport = controller.viewportSize
        if (current != null && !saving && viewport.width > 0f && viewport.height > 0f) {
            onSavingChange(true)
            val turns = controller.quarterTurns
            val transform = controller.transform
            scope.launch {
                val output = renderCropOutput(context, current, turns, transform, viewport, lowRam)
                if (output == null) {
                    showCropFailure(context)
                    onSavingChange(false)
                } else {
                    finishWithOutput(output)
                }
            }
        }
    }

    val onUseOriginal: () -> Unit = {
        if (!saving) {
            onSavingChange(true)
            scope.launch {
                if (viewModel.applyOriginalBackground(context, sourcePath)) {
                    navigator.pop()
                } else {
                    showCropFailure(context)
                    onSavingChange(false)
                }
            }
        }
    }

    val onCropWithGallery: () -> Unit = {
        if (!saving && galleryCropAvailable) {
            val output = ImageStorage.newCropOutput(context)
            val intent = galleryCropIntent(context, sourcePath, output, aspectX, aspectY)
            if (intent == null) {
                output.delete()
                showGalleryFailure(context)
            } else {
                pendingOutputPath = output.absolutePath
                val started = runCatching { galleryLauncher.launch(intent) }.isSuccess
                if (!started) {
                    pendingOutputPath = null
                    output.delete()
                    showGalleryFailure(context)
                }
            }
        }
    }

    return BackgroundCropActions(
        onClose = { if (!saving) navigator.pop() },
        onConfirm = onConfirm,
        onUseOriginal = onUseOriginal,
        onCropWithGallery = onCropWithGallery,
        onSelectRatio = { ratio -> if (!saving) onRatioSelect(ratio) },
        onRotate = { if (!saving) controller.rotate() },
        onReset = { if (!saving) onReset() },
    )
}

/** Bridges the gallery crop result back into the screen: read, then apply or report. */
private fun completeGalleryCrop(
    context: Context,
    viewModel: SettingsViewModel,
    result: ActivityResult,
    output: File,
    sourcePath: String,
    navigator: Navigator,
    scope: CoroutineScope,
    onSavingChange: (Boolean) -> Unit,
) {
    val emptyOutput = !output.isFile || output.length() == 0L
    if (result.resultCode == Activity.RESULT_CANCELED && emptyOutput) {
        output.delete()
        return
    }
    onSavingChange(true)
    scope.launch {
        val read = withContext(Dispatchers.IO) {
            ExternalCropper.readResult(context, result, output)
        }
        if (!read) {
            output.delete()
            showGalleryFailure(context)
            onSavingChange(false)
            return@launch
        }
        val applied = viewModel.finishBackgroundCrop(context, output, sourcePath)
        if (applied) {
            navigator.pop()
        } else {
            output.delete()
            showCropFailure(context)
            onSavingChange(false)
        }
    }
}

/** Renders and stores the manual crop; `null` means nothing usable was produced. */
private suspend fun renderCropOutput(
    context: Context,
    source: Bitmap,
    quarterTurns: Int,
    transform: CropTransform,
    viewport: Size,
    lowRam: Boolean,
): File? = withContext(Dispatchers.IO) {
    val cropped = renderCroppedBitmap(
        source = source,
        quarterTurns = quarterTurns,
        transform = transform,
        viewport = viewport,
        lowRam = lowRam,
    ) ?: return@withContext null
    val file = ImageStorage.newCropOutput(context)
    val saved = saveCropBitmap(cropped, file)
    cropped.recycle()
    if (saved) {
        file
    } else {
        file.delete()
        null
    }
}

private fun galleryCropIntent(
    context: Context,
    sourcePath: String,
    output: File,
    aspectX: Int,
    aspectY: Int,
): Intent? = ExternalCropper.createIntent(
    context = context,
    source = File(sourcePath),
    output = output,
    aspectX = aspectX,
    aspectY = aspectY,
)

private fun showCropFailure(context: Context) {
    Toast.makeText(context, R.string.background_crop_failed, Toast.LENGTH_SHORT).show()
}

private fun showGalleryFailure(context: Context) {
    Toast.makeText(context, R.string.background_crop_gallery_failed, Toast.LENGTH_SHORT).show()
}
