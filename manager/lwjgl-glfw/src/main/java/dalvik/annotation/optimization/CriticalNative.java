package dalvik.annotation.optimization;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 编译期 stub：ART 的 CriticalNative 注解。
 *
 * 真实定义在 Android 平台的 boot classpath 里，SDK 的 android.jar 不带它，
 * 所以纯 java 模块（:lwjgl-glfw）编译时需要一个同名占位。
 *
 * 运行时以 boot classpath 的实现为准：DEX 里保留的注解信息仍然能让 ART 把这个
 * 方法编译成 critical native 调用（不传 JNIEnv/jclass），这正是 libpojavexec
 * 的 critical_fcns 表所要求的调用约定。
 */
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.METHOD)
public @interface CriticalNative {
}
