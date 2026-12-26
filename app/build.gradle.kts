import java.util.Properties

plugins {
    id("com.android.application")
}

// storeFile, storePassword, keyAlias and keyPassword for a release. Without the file the debug key is used.
val signing = Properties().apply {
    val local = rootProject.file("keystore.properties")
    if (local.exists()) local.inputStream().use { load(it) }
}

android {
    namespace = "lolz.planetofangels.fossick"
    compileSdk = 37

    defaultConfig {
        applicationId = "lolz.planetofangels.fossick"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "1.0-beta1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += (findProperty("abis") as String? ?: "arm64-v8a").split(",") }
    }

    signingConfigs {
        create("release") {
            signing.getProperty("storeFile")?.let { storeFile = file(it) }
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword") ?: signing.getProperty("storePassword")
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName(if (signing.getProperty("storeFile") != null) "release" else "debug")
        }
    }

    testBuildType = "release"
    androidResources { noCompress += listOf("traineddata") }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation("androidx.webkit:webkit:1.18.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("info.guardianproject:tor-android:0.4.9.18.1")
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}

// tor-android is labelled as needing SDK 37.2 but uses nothing from it (its minSdk is 24)
tasks.configureEach {
    if (name.endsWith("AarMetadata")) enabled = false
}
