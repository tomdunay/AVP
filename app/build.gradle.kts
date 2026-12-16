plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

val avpAbi = providers.gradleProperty("avpAbi").orNull
val supportedAbis = listOf("armeabi-v7a", "arm64-v8a")
require(avpAbi == null || avpAbi in supportedAbis)
val releaseStore = providers.environmentVariable("AVP_STORE_FILE").orNull

android {
    if (!releaseStore.isNullOrBlank()) {
        signingConfigs.create("production") {
            storeFile = rootProject.file(releaseStore)
            storePassword = providers.environmentVariable("AVP_STORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("AVP_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("AVP_KEY_PASSWORD").get()
        }
    }
    namespace = "com.avp.tv"
    compileSdk = 36
    bundle { language { enableSplit = false } }

    defaultConfig {
        applicationId = "com.avp.tv"
        minSdk = 24
        targetSdk = 35
        versionCode = providers.gradleProperty("avpVersionCode").orNull?.toInt() ?: 8
        versionName = providers.gradleProperty("avpVersionName").orNull ?: "1.1.6"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // One APK for every device: 32-bit and 64-bit ARM libraries side by side
        // (Android picks the right one at install time). x86 libraries are left out.
        ndk {
            abiFilters += avpAbi?.let { listOf(it) } ?: supportedAbis
        }
    }

    if (providers.gradleProperty("avpLab").isPresent) {
        buildTypes.getByName("debug").applicationIdSuffix = ".lab"
        sourceSets.getByName("androidTest").assets.srcDir("build/fixtures")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            signingConfig = signingConfigs.findByName("production")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("benchmark") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            signingConfig = signingConfigs.getByName("debug")
            versionNameSuffix = "-benchmark"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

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

    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    testImplementation(libs.junit)
    // Real org.json for unit tests (the Android stub throws "not mocked")
    testImplementation(libs.org.json)
    testImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
