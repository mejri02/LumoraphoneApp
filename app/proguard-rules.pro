# Lumora R8 / ProGuard rules (release builds).

# Readable crash.log stack traces.
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# OkHttp / Okio optional platform providers that are not on Android.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**

# QR scanner (zxing-android-embedded) loads some classes by name.
-keep class com.journeyapps.barcodescanner.** { *; }
-keep class com.google.zxing.** { *; }

# Classes referenced only from the manifest are kept automatically; services are listed for clarity.
-keep class com.lumora.player.PlaybackService { *; }
-keep class com.lumora.player.DownloadService { *; }
