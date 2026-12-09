package com.tungsten.fcl.scoped;

import androidx.core.content.FileProvider;

/**
 * HCL 自己的 FileProvider。
 *
 * 合并进 HUI 后不能直接复用 androidx.core.content.FileProvider：宿主 :app 声明了同一个类名，
 * Manifest 合并器以 android:name 为节点键，两边的 authorities 会互相覆盖。换成独立子类即可共存。
 */
public class HclFileProvider extends FileProvider {
}
