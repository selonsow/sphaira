# Sphaira Browser R8 / ProGuard rules
-keepattributes SourceFile,LineNumberTable
-keepattributes *Annotation*

# Keep WebView JS/WebMessage bridge interfaces if any
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# AndroidX WebKit
-dontwarn androidx.webkit.**
