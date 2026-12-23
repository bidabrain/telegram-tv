import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Telegram API credentials (from https://my.telegram.org, never committed):
//   local builds: tg.apiId / tg.apiHash in telegram-tv/local.properties
//   CI:           TG_API_ID / TG_API_HASH environment variables (repository secrets)
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun cfg(prop: String, env: String): String =
    (System.getenv(env)?.takeIf { it.isNotBlank() } ?: localProps.getProperty(prop) ?: "").trim()
val tgApiId = cfg("tg.apiId", "TG_API_ID").ifEmpty { "0" }
val tgApiHash = cfg("tg.apiHash", "TG_API_HASH")

// TDLib (Java bindings + libtdjni.so), unpacked from the CI artifact into telegram-tv/tdlib/.
val tdlibDir = rootProject.file("tdlib")

android {
    namespace = "com.hk1box.tgtv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.hk1box.tgtv"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters += listOf("arm64-v8a") }
        buildConfigField("int", "TG_API_ID", tgApiId)
        buildConfigField("String", "TG_API_HASH", "\"$tgApiHash\"")
    }

    sourceSets["main"].java.srcDir(File(tdlibDir, "java"))
    sourceSets["main"].jniLibs.srcDir(File(tdlibDir, "libs"))

    // Release signing: KEYSTORE = path of the keystore. Password and alias default to the values every
    // Android debug keystore uses, so a debug.keystore works with no other settings; set
    // KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD for any other key. Without KEYSTORE the local debug key is used.
    val ks = System.getenv("KEYSTORE")?.takeIf { it.isNotBlank() && file(it).exists() }
    signingConfigs {
        if (ks != null) create("release") {
            storeFile = file(ks)
            fun env(name: String, default: String) = System.getenv(name)?.takeIf { it.isNotBlank() } ?: default
            storePassword = env("KEYSTORE_PASSWORD", "android")
            keyAlias = env("KEY_ALIAS", "androiddebugkey")
            keyPassword = env("KEY_PASSWORD", "android")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (ks != null) "release" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        jniLibs { useLegacyPackaging = false }
    }
}

tasks.named("preBuild") {
    doFirst {
        if (!File(tdlibDir, "java/org/drinkless/tdlib/TdApi.java").exists() ||
            !File(tdlibDir, "libs/arm64-v8a/libtdjni.so").exists())
            throw GradleException("TDLib not found in ${tdlibDir}: unpack the tdlib-android artifact there (see README)")
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(bom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.annotation:annotation:1.9.1") // TdApi.java uses @IntDef

    val media3 = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-ui:$media3")

    implementation("com.google.zxing:core:3.5.3") // login QR code
}
