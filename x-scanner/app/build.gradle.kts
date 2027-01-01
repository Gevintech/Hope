import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val testAppId = "ca-app-pub-3940256099942544~3347511713"
val testRewardedId = "ca-app-pub-3940256099942544/5224354917"
val admobAppId = providers.gradleProperty("ADMOB_APP_ID").getOrElse(testAppId)
val testInterstitialId = "ca-app-pub-3940256099942544/1033173712"
// Empty means no ads at breaks. A test ad must never reach a release build.
val admobInterstitialId = providers.gradleProperty("ADMOB_INTERSTITIAL_ID").getOrElse("")
val admobRewardedId = providers.gradleProperty("ADMOB_REWARDED_ID").getOrElse(testRewardedId)

// Optional upload key: see README. Without it, release builds are signed with the debug
// key, which is fine for sideloading and is rejected by Google Play.
val keystoreFile = rootProject.file("keystore.properties")
val keystore = Properties().apply { if (keystoreFile.exists()) keystoreFile.inputStream().use(::load) }

android {
    namespace = "com.xscanner.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.gevintech.xscanner"
        minSdk = 24
        targetSdk = 36
        versionCode = 11
        versionName = "1.6.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "PRIVACY_URL", "\"${providers.gradleProperty("PRIVACY_URL").get()}\"")
        androidResources.localeFilters += "en"
    }

    signingConfigs {
        if (keystoreFile.exists()) create("upload") {
            storeFile = rootProject.file(keystore.getProperty("storeFile"))
            storePassword = keystore.getProperty("storePassword")
            keyAlias = keystore.getProperty("keyAlias")
            keyPassword = keystore.getProperty("keyPassword")
        }
    }

    buildTypes {
        debug {
            // Debug builds always use test ads. Tapping your own live ads can get an AdMob account banned.
            manifestPlaceholders["admobAppId"] = testAppId
            buildConfigField("String", "REWARDED_ID", "\"$testRewardedId\"")
            buildConfigField("String", "INTERSTITIAL_ID", "\"$testInterstitialId\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("debug")
            manifestPlaceholders["admobAppId"] = admobAppId
            buildConfigField("String", "REWARDED_ID", "\"$admobRewardedId\"")
            buildConfigField("String", "INTERSTITIAL_ID", "\"$admobInterstitialId\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging.resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/versions/9/OSGI-INF/MANIFEST.MF")
}

kotlin.compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.12.1")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("sh.calvin.reorderable:reorderable:3.0.0")

    // Scanning, OCR and PDF: all of it runs on the device.
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    // The camera for scanning a book page after page.
    val camerax = "1.5.2"
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("com.google.guava:guava:33.4.8-android") // Holds a type the camera API returns; R8 strips the rest.

    // The Premium subscription.
    implementation("com.android.billingclient:billing:8.3.0")

    // Rewarded ads and the consent form required in the EEA and UK.
    implementation("com.google.android.gms:play-services-ads:24.9.0")
    implementation("com.google.android.ump:user-messaging-platform:4.0.0")

    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
}
