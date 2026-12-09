package com.tungsten.fcl.scoped;

import androidx.core.content.FileProvider;

/**
 * HCL 自己的 FileProvider。
 *
 * 合并进 HUI 后不能直接复用 androidx.core.content.FileProvider：宿主 :app 也声明了同一个类名，
 * Manifest 合并器以 android:name 为节点键，两边的 authorities / FILE_PROVIDER_PATHS 会互相覆盖，
 * 直接报 "is also present at [:FCL]"。换成一个独立子类即可让两个 provider 共存，
 * authorities 仍由 FCL/build.gradle.kts 里的 resValue（com.sukisu.hui.hcl.provider）决定。
 */
public class HclFileProvider extends FileProvider {
}
