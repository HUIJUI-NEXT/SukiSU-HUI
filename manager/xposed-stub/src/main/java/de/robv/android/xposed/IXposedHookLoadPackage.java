package de.robv.android.xposed;

import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 传统 Xposed 模块入口。assets/xposed_init 里写的类必须实现它，
 * LSPosed 在目标进程加载时回调 handleLoadPackage。
 */
public interface IXposedHookLoadPackage extends IXposedMod {
    void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable;
}
