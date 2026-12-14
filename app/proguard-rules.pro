# R8 rules for the release build (isMinifyEnabled = true).

# Readable stack traces in Play Console crash reports (paired with the mapping file
# that AGP puts in the App Bundle).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# YubiKit: keep whole, including the vendored copies under com.yubico.yubikit.
-keep class com.yubico.yubikit.** { *; }

# Bouncy Castle registers algorithms by class name and loads them with reflection.
-keep class org.bouncycastle.** { *; }
-dontwarn org.bouncycastle.**

-dontwarn org.jspecify.annotations.**
-dontwarn org.slf4j.**
-dontwarn javax.naming.**

# ML Kit / Google code scanner: play-services-code-scanner 16.1.0 ships no consumer rules, and R8
# full mode (default since AGP 9) strips internals it looks up at runtime, so
# GmsBarcodeScanning.getClient() throws a NullPointerException in release builds only.
# https://github.com/googlesamples/mlkit/issues/1018
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_code_scanner.** { *; }
-keep class com.google.android.gms.internal.mlkit_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_barcode.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_barcode_bundled.** { *; }
-dontwarn com.google.android.gms.internal.mlkit_**
