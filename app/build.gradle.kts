plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.avp.tv"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.avp.tv"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // One APK for every device: 32-bit and 64-bit ARM libraries side by side
        // (Android picks the right one at install time). x86 libraries are left out.
        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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

    // Installs the baseline profile (Compose's + src/main/baseline-prof.txt) on sideloaded installs,
    // so Android precompiles the UI instead of interpreting it. Without it the BRAVIA ran AVP
    // fully interpreted (status=verify): ~29 ms frames during D-pad navigation vs ~13 ms compiled.
    implementation(libs.androidx.profileinstaller)
    implementation(libs.kotlinx.coroutines.android)

    // VLC for Android playback engine (LAN / SMB / IPTV / all codecs)
    implementation(libs.libvlc.all)

    // Fast SMB2/3 network directory client + jCIFS-ng SMBv1/2/3 fallback (for READYSHARE/older routers)
    implementation(libs.smbj)
    implementation(libs.jcifs.ng)

    // Share AVP (phones/tablets): QR code for the download address, and ADB client to push the app onto TVs
    implementation(libs.zxing.core)
    implementation(libs.dadb)

    testImplementation(libs.junit)
    // Real org.json for unit tests (the Android stub throws "not mocked")
    testImplementation(libs.org.json)
    testImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
