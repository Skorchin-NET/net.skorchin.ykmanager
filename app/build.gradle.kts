import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "net.skorchin.ykmanager"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    // Only used to extract native debug symbols for the release bundle (the app has no C/C++
    // code of its own). Preinstalled on GitHub's Ubuntu runners; AGP downloads it if missing.
    ndkVersion = "29.0.14206865"

    defaultConfig {
        applicationId = "net.skorchin.ykmanager"
        minSdk = 24
        targetSdk = 36
        versionCode = 81
        versionName = "2.55"
    }

    // Release signing material is resolved, in order, from:
    //   1. keystore.properties at the project root (local developer builds), or
    //   2. the YK_KEYSTORE_FILE / YK_KEYSTORE_PASSWORD / YK_KEY_ALIAS / YK_KEY_PASSWORD
    //      environment variables (GitHub Actions, see .github/workflows/release.yml).
    // If neither is present the release build is signed with the debug key so CI
    // builds on forks and pull requests still produce an installable package.
    val releaseSigning: Map<String, String>? = run {
        val propsFile = rootProject.file("keystore.properties")
        if (propsFile.exists()) {
            val props = Properties()
            propsFile.inputStream().use { props.load(it) }
            mapOf(
                "storeFile" to rootProject.file(props.getProperty("storeFile")).absolutePath,
                "storePassword" to props.getProperty("storePassword"),
                "keyAlias" to props.getProperty("keyAlias"),
                "keyPassword" to props.getProperty("keyPassword"),
            )
        } else {
            val file = System.getenv("YK_KEYSTORE_FILE")
            if (!file.isNullOrBlank() && File(file).exists()) {
                mapOf(
                    "storeFile" to file,
                    "storePassword" to (System.getenv("YK_KEYSTORE_PASSWORD") ?: ""),
                    "keyAlias" to (System.getenv("YK_KEY_ALIAS") ?: ""),
                    "keyPassword" to (System.getenv("YK_KEY_PASSWORD") ?: ""),
                )
            } else null
        }
    }

    signingConfigs {
        if (releaseSigning != null) {
            create("release") {
                storeFile = File(releaseSigning.getValue("storeFile"))
                storePassword = releaseSigning.getValue("storePassword")
                keyAlias = releaseSigning.getValue("keyAlias")
                keyPassword = releaseSigning.getValue("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // R8 shrinks and obfuscates the release build. AGP puts the R8 mapping file
            // (deobfuscation) and native debug symbols inside the App Bundle, and Play picks
            // them up from there, so crash and ANR reports in Play Console are readable.
            isMinifyEnabled = true
            isShrinkResources = true
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
            signingConfig = if (releaseSigning != null) {
                signingConfigs.getByName("release")
            } else {
                logger.warn("FobHelm: no release keystore found; signing release build with the debug key.")
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        // Hardware test builds: the release build (same R8 and signing) installed as a separate
        // app, "FobHelm Test" (net.skorchin.ykmanager.test), next to the Play or GitHub copy.
        // It never goes to Play, so test builds don't need versionCode bumps and don't use up
        // codes the next release needs. Build with ./gradlew :app:assembleHwtest, or run the
        // "Test build" workflow on a branch. Resources in app/src/hwtest/ rename the app.
        create("hwtest") {
            initWith(getByName("release"))
            applicationIdSuffix = ".test"
            versionNameSuffix = "-test"
            matchingFallbacks += listOf("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }


    packaging {
        resources {
            excludes += setOf(
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
            )
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

// Lock the release runtime classpath so software-composition analysis (OSV-Scanner,
// Dependabot) sees exactly what ships. Refresh with:
//   ./gradlew :app:dependencies --configuration releaseRuntimeClasspath --write-locks
configurations.matching { it.name == "releaseRuntimeClasspath" }.configureEach {
    resolutionStrategy.activateDependencyLocking()
}

// Build tooling only (nothing here ships in the app): Android lint resolves its own
// classpath (androidLintTool), which pulls in an older Guava that GitHub's dependency
// graph flags (GHSA-xxph-c9ww-hj94, fixed in 33.7.2). The root buildscript constraint
// doesn't reach this configuration, so raise it here. Drop once AGP's lint ships 33.7.2+.
configurations.matching { it.name == "androidLintTool" }.configureEach {
    dependencyConstraints.add(
        project.dependencies.constraints.create("com.google.guava:guava:33.8.0-jre") {
            because("GHSA-xxph-c9ww-hj94 fixed in 33.7.2")
        }
    )
}

dependencies {
    // Yubico Android SDK (YubiKit)
    val yubikit = "3.4.0"
    implementation("com.yubico.yubikit:android:$yubikit")
    implementation("com.yubico.yubikit:management:$yubikit")
    implementation("com.yubico.yubikit:yubiotp:$yubikit")
    implementation("com.yubico.yubikit:oath:$yubikit")
    implementation("com.yubico.yubikit:piv:$yubikit")
    implementation("com.yubico.yubikit:openpgp:$yubikit")
    implementation("com.yubico.yubikit:fido:$yubikit")
    implementation("com.yubico.yubikit:support:$yubikit")

    // Android Credential Manager provider API (passkey provider, Android 14+)
    implementation("androidx.credentials:credentials:1.6.0")

    // X.509 certificate / CSR generation and PKCS#12 / PEM import for PIV
    implementation("org.bouncycastle:bcpkix-jdk18on:1.87")
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")

    // QR code scanning for adding OATH accounts
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    // Reading QR codes from picked images (screenshots, styled codes); ZXing is the fallback.
    implementation("com.google.android.gms:play-services-mlkit-barcode-scanning:18.3.1")

    // Jetpack Compose
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // AndroidX
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}
