package com.hui.agent.ui.state

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/** Start/stop global decorative motion when the app leaves the foreground. */
@Stable
object AppVisibility {
    var resumed by mutableIntStateOf(1)
        private set
    fun onResume() { resumed = 2 }
    fun onPause() { resumed = 1 }
}
