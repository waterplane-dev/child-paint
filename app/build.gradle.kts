import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Release signing comes from the UPLOAD_* environment first (UPLOAD_STORE_FILE,
// UPLOAD_STORE_PASSWORD, UPLOAD_KEY_ALIAS, UPLOAD_KEY_PASSWORD — the last
// defaults to the store password), else from an untracked keystore.properties
// (see keystore.properties.example). When neither is there — a fresh clone, or
// CI — the release build is left unsigned on purpose: falling back to the debug
// key would produce an artifact that looks shippable and that Play rejects on upload.
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    val env = System.getenv()
    if (!env["UPLOAD_STORE_FILE"].isNullOrEmpty()) {
        val missing = listOf("UPLOAD_STORE_PASSWORD", "UPLOAD_KEY_ALIAS").filter { env[it].isNullOrEmpty() }
        if (missing.isNotEmpty()) throw GradleException("UPLOAD_STORE_FILE is set but ${missing.joinToString()} is not")
        setProperty("storeFile", env["UPLOAD_STORE_FILE"])
        setProperty("storePassword", env["UPLOAD_STORE_PASSWORD"])
        setProperty("keyAlias", env["UPLOAD_KEY_ALIAS"])
        setProperty("keyPassword", env["UPLOAD_KEY_PASSWORD"].takeUnless { it.isNullOrEmpty() } ?: env["UPLOAD_STORE_PASSWORD"])
    } else if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}
val hasReleaseKeystore = keystoreProperties.containsKey("storeFile")

android {
    namespace = "com.childpaint"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.johanneshoh.childpaint"
        minSdk = 24
        targetSdk = 36
        versionCode = 4
        versionName = "1.3"
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        viewBinding = true
        // The parent panel prints the version, so a build that never finished
        // installing is visible instead of looking like a missing feature.
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // PaintCanvasViewTest builds the real view, which loads the caption font and
    // the knob glyphs from the app's own resources.
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    // AGP otherwise writes a Google-encrypted dependency list into the APK
    // signing block. F-Droid's scanner rejects that blob, and nobody but Google
    // can read it. The bundle keeps it: Play is the one reader it is meant for.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = true
    }
}

// Pinned to the newest versions that build against AGP 8.13.2 / compileSdk 36.
// The current androidx releases require AGP 9.1 and compileSdk 37; that upgrade
// is a separate piece of work (AGP 9 changes the DSL) and is not needed to
// satisfy Play's target-API rule, which targetSdk 36 already meets.
dependencies {
    implementation("androidx.core:core-ktx:1.20.0")
    // PickVisualMedia: the system photo picker, which needs no gallery permission
    // and shows the child's whole library to nobody but the person holding it.
    implementation("androidx.activity:activity:1.8.2")
    // Reads the rotation of a picked photo before Android 9 decodes it upright by
    // itself. The framework ExifInterface on those versions has known parsing
    // bugs, and a picked photo is a file from anywhere.
    implementation("androidx.exifinterface:exifinterface:1.3.6")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("com.google.android.material:material:1.14.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.2")

    testImplementation("junit:junit:4.13.2")
    // Rect, RectF, org.json and SharedPreferences are throwing stubs in a plain JVM
    // test. Robolectric supplies real ones, so the saved-picture format and the
    // kid-mode clock can be tested without a device.
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core:1.6.1")
}
