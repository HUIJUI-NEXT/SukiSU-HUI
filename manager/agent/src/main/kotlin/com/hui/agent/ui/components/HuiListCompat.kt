package com.hui.agent.ui.components

import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.ui.Modifier

/** Move existing items only. Message appearance is handled by the chat's own entrance. */
fun Modifier.huiItemPlacement(scope: LazyItemScope): Modifier =
    with(scope) { this@huiItemPlacement.animateItem(fadeInSpec = null, fadeOutSpec = null) }
