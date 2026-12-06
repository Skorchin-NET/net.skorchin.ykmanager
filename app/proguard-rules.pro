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
