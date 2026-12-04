# Basic ProGuard rules for AURA
-keep class com.aura.mvp.** { *; }
-dontwarn okio.**
-dontwarn okhttp3.**
-keepattributes *Annotation*, Signature
