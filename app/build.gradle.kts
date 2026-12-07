import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// ---------------------------------------------------------------------------
// Release signing
//
// Each value is looked up in this order (first non-blank wins):
//   1. Environment variable          e.g. AVP_KEYSTORE_FILE
//   2. Gradle property               e.g. -PAVP_KEYSTORE_FILE=... or ~/.gradle/gradle.properties
//   3. keystore.properties           in the repo root (git-ignored, never commit it)
//
// Keys: AVP_KEYSTORE_FILE, AVP_KEYSTORE_PASSWORD, AVP_KEY_ALIAS, AVP_KEY_PASSWORD
// See docs/RELEASE_SIGNING.md for how to create the keystore.
// ---------------------------------------------------------------------------
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}

fun signingValue(key: String): String? =
    System.getenv(key)?.takeIf { it.isNotBlank() }
        ?: (project.findProperty(key) as String?)?.takeIf { it.isNotBlank() }
        ?: keystoreProperties.getProperty(key)?.takeIf { it.isNotBlank() }

val releaseKeystorePath = signingValue("AVP_KEYSTORE_FILE")
val releaseKeystorePassword = signingValue("AVP_KEYSTORE_PASSWORD")
val releaseKeyAlias = signingValue("AVP_KEY_ALIAS")
// Default to the store password: PKCS12 keystores (keytool's default) use one password for both.
val releaseKeyPassword = signingValue("AVP_KEY_PASSWORD") ?: releaseKeystorePassword

val hasReleaseSigning = listOf(releaseKeystorePath, releaseKeystorePassword, releaseKeyAlias)
    .all { it != null }
// Set -PrequireReleaseSigning=true (e.g. in CI) to fail instead of falling back to the debug key.
val requireReleaseSigning = project.findProperty("requireReleaseSigning") == "true"

android {
    namespace = "com.avp.tv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.avp.tv"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseKeystorePath!!)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            if (project.findProperty("includeArm64") == "true") {
                include("armeabi-v7a", "arm64-v8a")
            } else {
                include("armeabi-v7a")
            }
            isUniversalApk = false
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
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/INDEX.LIST",
                "META-INF/io.netty.versions.properties"
            )
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)

    // VLC for Android playback engine (LAN / SMB / IPTV / all codecs)
    implementation(libs.libvlc.all)

    // Fast SMB2/3 network directory client + jCIFS-ng SMBv1/2/3 fallback (for READYSHARE/older routers)
    implementation(libs.smbj)
    implementation(libs.jcifs.ng)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

// Warn (or fail) only when a release build is actually requested, so debug builds stay quiet.
gradle.taskGraph.whenReady {
    val buildsRelease = allTasks.any { it.project == project && it.name.contains("Release") }
    if (buildsRelease && !hasReleaseSigning) {
        val message = "Release signing is not configured (AVP_KEYSTORE_FILE, AVP_KEYSTORE_PASSWORD, " +
            "AVP_KEY_ALIAS). See docs/RELEASE_SIGNING.md."
        if (requireReleaseSigning) {
            throw GradleException(message)
        }
        logger.warn("WARNING: $message Falling back to the DEBUG key; do not distribute this build.")
    }
}
