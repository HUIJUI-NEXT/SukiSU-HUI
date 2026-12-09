package de.robv.android.xposed.callbacks;

import android.content.pm.ApplicationInfo;

/**
 * 包加载回调的参数载体。字段名与顺序必须与真实 API 完全一致——
 * 运行时 LSPosed 实例化的是它自己的类，模块这边只按名字读字段。
 */
public class XC_LoadPackage {

    public static final class LoadPackageParam {
        public String packageName;
        public String processName;
        public ClassLoader classLoader;
        public ApplicationInfo appInfo;
        public boolean isFirstApplication;
    }
}
