import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing: keystore.properties in the repository root (never committed) or GSD_*
// environment variables (CI). Without either, release builds use the local debug key; CI sets
// GSD_REQUIRE_RELEASE_KEY so that a release can never go out with it.
val releaseKey: Map<String, String>? = run {
    val file = rootProject.file("keystore.properties")
    val props = Properties().apply { if (file.isFile) file.inputStream().use(::load) }
    fun get(prop: String, env: String) = props.getProperty(prop) ?: System.getenv(env)
    val storeFile = get("storeFile", "GSD_STORE_FILE") ?: return@run null
    mapOf(
        "storeFile" to storeFile,
        "storePassword" to (get("storePassword", "GSD_STORE_PASSWORD") ?: ""),
        "keyAlias" to (get("keyAlias", "GSD_KEY_ALIAS") ?: ""),
        "keyPassword" to (get("keyPassword", "GSD_KEY_PASSWORD") ?: ""),
    )
}

if (releaseKey == null && System.getenv("GSD_REQUIRE_RELEASE_KEY") == "true") {
    throw GradleException("Release key required: set keystore.properties or GSD_STORE_FILE and friends")
}

android {
    namespace = "tools.apachi.gnssspoofdetector"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "tools.apachi.gnssspoofdetector"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.2.0"
    }

    signingConfigs {
        if (releaseKey != null) {
            create("release") {
                storeFile = file(releaseKey.getValue("storeFile"))
                storePassword = releaseKey.getValue("storePassword")
                keyAlias = releaseKey.getValue("keyAlias")
                keyPassword = releaseKey.getValue("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    dependenciesInfo {
        // The dependency block is encrypted for Google; keep it out of APKs (F-Droid flags it).
        includeInApk = false
        includeInBundle = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        // Lists the app under Settings > System > Languages > App languages (Android 13+),
        // with the languages that have a values-xx folder.
        generateLocaleConfig = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
}
