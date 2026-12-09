package de.robv.android.xposed.callbacks;

import java.lang.reflect.Member;

/**
 * 方法 hook 回调的桩。签名与真实 API 一致：beforeHookedMethod / afterHookedMethod
 * 接收 MethodHookParam，Unhook 提供 unhook()。
 */
public abstract class XC_MethodHook {

    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
    }

    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
    }

    public static final class MethodHookParam {
        public Member method;
        public Object thisObject;
        public Object[] args;
        private Object result;
        private Throwable throwable;

        public Object getResult() {
            return result;
        }

        public void setResult(Object result) {
            this.result = result;
        }

        public Throwable getThrowable() {
            return throwable;
        }

        public void setThrowable(Throwable throwable) {
            this.throwable = throwable;
        }
    }

    public final class Unhook {
        public void unhook() {
            throw new UnsupportedOperationException("stub");
        }
    }
}
