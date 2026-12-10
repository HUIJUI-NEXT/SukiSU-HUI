package com.sukisu.hui.data.model

import android.content.pm.PackageInfo
import android.os.Parcelable
import kotlinx.parcelize.Parcelize
import com.sukisu.hui.Natives

const val WEBVIEW_ZYGOTE_UID = 1053
const val WEBVIEW_ZYGOTE_PROFILE_KEY = "webview_zygote"

@Parcelize
data class AppInfo(
    val label: String,
    val packageInfo: PackageInfo,
    val profile: Natives.Profile?,
    val profileKey: String = packageInfo.packageName,
    val special: Boolean = false,
) : Parcelable {
    val packageName: String
        get() = packageInfo.packageName

    val displayIdentifier: String
        get() = if (special) profileKey else packageName
    val uid: Int
        // applicationInfo 在 API 33 之后是 nullable：包被卸载、或者被包可见性挡住时
        // 它就是 null。原来这里直接 !!，查询一个刚卸载的包会把整个列表打崩。
        get() = packageInfo.applicationInfo?.uid ?: -1

    val isWebViewZygote: Boolean
        get() = special && uid == WEBVIEW_ZYGOTE_UID

    val allowSu: Boolean
        get() = !isWebViewZygote && profile != null && profile.allowSu
    val hasCustomProfile: Boolean
        get() {
            return profile != null && if (isWebViewZygote) {
                !profile.nonRootUseDefault
            } else if (profile.allowSu) {
                !profile.rootUseDefault
            } else {
                !profile.nonRootUseDefault
            }
        }
}
