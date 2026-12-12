-keepattributes *Annotation*,InnerClasses,EnclosingMethod,Signature,Exceptions
-renamesourcefileattribute SourceFile

# Keep virtualization reflection & JNI core intact
-keep class top.niunaijun.blackbox.** { *; }
-keep class top.niunaijun.jnihook.** { *; }
-keep class top.niunaijun.blackreflection.** { *; }
-keep class black.** { *; }
-keep class mirror.** { *; }
-keep class me.weishu.** { *; }
-keep class android.** { *; }
-keep class com.android.** { *; }

-keep @top.niunaijun.blackreflection.annotation.BClass class * { *; }
-keep @top.niunaijun.blackreflection.annotation.BClassName class * { *; }
-keep @top.niunaijun.blackreflection.annotation.BClassNameNotProcess class * { *; }

# Keep Shizuku IPC reflection methods (Shizuku.newProcess)
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }

-dontwarn black.**
-dontwarn top.niunaijun.**
-dontwarn android.**
-dontwarn com.android.**
-dontwarn dalvik.**
-dontwarn org.lsposed.**
