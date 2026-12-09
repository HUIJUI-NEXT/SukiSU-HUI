package com.sukisu.hui.ui.component

import com.sukisu.hui.design.tokens.HuiRadius
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.sukisu.hui.R
import com.sukisu.hui.ui.util.HomeCardSticker
import com.sukisu.hui.ui.util.HomeCardStickerTransform
import com.sukisu.hui.ui.util.HomeCardImageStyle
import com.sukisu.hui.ui.util.HomeLayout
import com.sukisu.hui.ui.util.HomeStatusAlignment
import com.sukisu.hui.ui.util.HomeStatusStyle
import java.io.File

/**
 * Draws every sticker over a status card in list order. [cardWidth] is the card's measured
 * width; placement and size are stored as fractions of it so the stickers keep their relative
 * position on the home card, the preview and the editor stage.
 *
 * When [heightNormalized] is true (the immersive banner), the vertical position uses the card
 * height instead and the size is capped so a sticker cannot exceed the card. The classic card
 * keeps the original width-only math.
 */
@Composable
fun HomeCardStickerOverlays(
    stickers: List<HomeCardSticker>,
    cardWidth: Dp,
    cardHeight: Dp = 0.dp,
    heightNormalized: Boolean = false,
    modifier: Modifier = Modifier,
) {
    stickers.forEach { sticker ->
        key(sticker.path) {
            HomeCardStickerOverlay(
                path = sticker.path,
                transform = sticker.transform,
                cardWidth = cardWidth,
                cardHeight = cardHeight,
                heightNormalized = heightNormalized,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun HomeCardStickerOverlay(
    path: String,
    transform: HomeCardStickerTransform,
    cardWidth: Dp,
    cardHeight: Dp,
    heightNormalized: Boolean,
    modifier: Modifier = Modifier,
) {
    if (path.isBlank()) return
    val size = if (heightNormalized && cardHeight > 0.dp) {
        cardWidth * transform.size.coerceAtMost(
            transform.maxSizeFor(cardWidth.value, cardHeight.value)
        )
    } else {
        cardWidth * transform.size
    }
    val rawX = (cardWidth - size) / 2 + cardWidth * transform.offsetX
    val x = if (heightNormalized && cardWidth > 0.dp) {
        rawX.coerceIn(0.dp, (cardWidth - size).coerceAtLeast(0.dp))
    } else {
        rawX
    }
    val y = if (heightNormalized && cardHeight > 0.dp) {
        val raw = (cardHeight - size) / 2 + cardHeight * transform.resolvedOffsetYPct()
        val maxY = (cardHeight - size).coerceAtLeast(0.dp)
        raw.coerceIn(0.dp, maxY)
    } else {
        (cardWidth - size) / 2 + cardWidth * transform.offsetY
    }
    Image(
        painter = rememberAsyncImagePainter(
            model = ImageRequest.Builder(LocalContext.current)
                .data(File(path))
                .crossfade(true)
                .build()
        ),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
            .offset(x = x, y = y)
            .size(size)
            .graphicsLayer { rotationZ = transform.rotation }
            .clip(RoundedCornerShape(size * 0.24f)),
    )
}

@Composable
fun HomeCardStickerThumbnail(
    path: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(HuiRadius.small)
    Image(
        painter = rememberAsyncImagePainter(
            model = ImageRequest.Builder(LocalContext.current)
                .data(File(path))
                .crossfade(true)
                .build()
        ),
        contentDescription = stringResource(R.string.settings_home_card_sticker),
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(44.dp)
            .clip(shape)
            .then(if (selected) Modifier.border(2.dp, accentColor, shape) else Modifier)
            .clickable(onClick = onClick),
    )
}

/**
 * Editor stage: the same card proportions as the home card with draggable stickers.
 * The selected sticker follows the drag and commits on gesture end; tapping another sticker
 * selects it instead.
 */
@Composable
fun HomeCardStickerStage(
    backgroundImagePath: String,
    stickers: List<HomeCardSticker>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onTransformChange: (Int, HomeCardStickerTransform) -> Unit,
    onTransformCommit: (Int, HomeCardStickerTransform) -> Unit,
    containerColor: Color,
    contentColor: Color,
    accentColor: Color,
    accentContentColor: Color,
    modifier: Modifier = Modifier,
    layout: HomeLayout = HomeLayout.CLASSIC,
    imageStyle: HomeCardImageStyle = HomeCardImageStyle.BANNER,
    statusScale: Float = HomeStatusStyle.SCALE_DEFAULT,
    statusWidthFraction: Float = HomeStatusStyle.WIDTH_DEFAULT,
    pillScale: Float = HomeStatusStyle.PILL_SCALE_DEFAULT,
    statusAlignment: HomeStatusAlignment = HomeStatusAlignment.START,
) {
    val backgroundPainter = backgroundImagePath.takeIf { it.isNotBlank() && File(it).isFile }?.let { path ->
        rememberAsyncImagePainter(
            model = ImageRequest.Builder(LocalContext.current)
                .data(File(path))
                .crossfade(true)
                .build()
        )
    }
    if (layout == HomeLayout.IMMERSIVE) {
        ImmersiveBannerStickerStage(
            backgroundImagePath = backgroundImagePath,
            stickers = stickers,
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            onTransformChange = onTransformChange,
            onTransformCommit = onTransformCommit,
            containerColor = containerColor,
            contentColor = contentColor,
            accentColor = accentColor,
            accentContentColor = accentContentColor,
            statusScale = statusScale,
            modifier = modifier,
            imageStyle = imageStyle,
            statusWidthFraction = statusWidthFraction,
            pillScale = pillScale,
            statusAlignment = statusAlignment,
        )
        return
    }

    ClassicStickerCard(
        backgroundPainter = backgroundPainter,
        stickers = stickers,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        onTransformChange = onTransformChange,
        onTransformCommit = onTransformCommit,
        containerColor = containerColor,
        contentColor = contentColor,
        accentColor = accentColor,
        accentContentColor = accentContentColor,
        modifier = modifier,
    )
}
