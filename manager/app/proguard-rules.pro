# Protobuf
-shrinkunusedprotofields

# Commons-compress
-dontwarn com.github.luben.zstd.**

# JNI entry points are exported with their class and method names from C++.
-keep class com.sukisu.hui.Natives { *; }
-keep class com.sukisu.hui.magica.AppZygotePreload { *; }
