package com.hui.agent.ui.neu

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier

/**
 * HyperNeuMorphic 玻璃态 Provider：注入 HyperColors / GlassTokens 两个 CompositionLocal，
 * 全屏铺 Mesh 光斑背景（玻璃态默认且唯一皮肤）。
 */
@Composable
fun HyperNeuProvider(dark: Boolean, content: @Composable () -> Unit) {
    val hyper = if (dark) DarkHyperColors else LightHyperColors
    val glass = glassTokensFor(dark)
    CompositionLocalProvider(
        LocalHyperColors provides hyper,
        LocalGlassTokens provides glass,
    ) {
        Box(Modifier.fillMaxSize().background(hyper.background)) {
            GlassMeshBackground(glass)
            content()
        }
    }
}
