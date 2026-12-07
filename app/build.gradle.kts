plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "org.videomator"
    compileSdk = 34

    defaultConfig {
        applicationId = "org.videomator"
        minSdk = 24
        targetSdk = 34
        versionCode = 10
        versionName = "0.7.0"
        // Fork releases: CI passes the version derived from the git tag
        // (see .github/workflows/release.yml). Unset for normal builds.
        (findProperty("vmVersionName") as String?)?.let { versionName = it }
        (findProperty("vmVersionCode") as String?)?.toIntOrNull()?.let { versionCode = it }
        manifestPlaceholders["appLabel"] = "Videomator"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        debug {
            // Installs next to the F-Droid release for testing
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            // Fork releases (CI): own package next to the F-Droid build,
            // e.g. -PvmApplicationIdSuffix=.mbr -> org.videomator.mbr
            (findProperty("vmApplicationIdSuffix") as String?)?.takeIf { it.isNotBlank() }?.let {
                applicationIdSuffix = it
                manifestPlaceholders["appLabel"] = "Videomator ${it.removePrefix(".")}"
            }
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions {
        jvmTarget = "1.8"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.8"
    }
    
    // F-Droid compatibility settings
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.7.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.7.0")
    implementation("androidx.activity:activity-compose:1.8.2")
    implementation(platform("androidx.compose:compose-bom:2023.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Compose Navigation
    implementation("androidx.navigation:navigation-compose:2.7.7")
    
    // Kotlinx Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
    
    // Gson for JSON serialization
    implementation("com.google.code.gson:gson:2.10.1")

    // Unit tests
    testImplementation("junit:junit:4.13.2")
}