# Protobuf
-shrinkunusedprotofields

# Commons-compress
-dontwarn com.github.luben.zstd.**

# SLF4J's optional desktop binding is absent on Android; the API falls back to NOP.
-dontwarn org.slf4j.impl.StaticLoggerBinder

# JNI entry points are exported with their class and method names from C++.
-keep class com.sukisu.hui.Natives { *; }
-keep class com.sukisu.hui.magica.AppZygotePreload { *; }
