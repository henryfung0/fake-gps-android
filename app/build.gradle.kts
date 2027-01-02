plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val sentryDsn: String = (project.findProperty("sentryDsn") as? String)
    ?: System.getenv("SENTRY_DSN")
    ?: ""

android {
    namespace = "com.example.fakegps"
    compileSdk = 34
    buildToolsVersion = "34.0.0"

    defaultConfig {
        applicationId = "com.example.fakegps"
        minSdk = 26 // Health Connect client requires API 26+
        targetSdk = 33
        versionCode = 40
        versionName = "1.9.2"

        val escapedDsn = sentryDsn.replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "SENTRY_DSN", "\"$escapedDsn\"")
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("org.jetbrains.kotlin:kotlin-stdlib:1.9.24")
    implementation("androidx.core:core:1.10.1")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.android.gms:play-services-location:21.0.1")
    implementation("io.sentry:sentry-android-core:8.69.1")
    // Health Connect steps (Settings -> Steps). Pinned to the last
    // client that builds with this project's AGP 8.5 / compileSdk 34;
    // 1.1.0+ needs compileSdk 36 + AGP 8.9.1.
    implementation("androidx.health.connect:connect-client:1.1.0-alpha07")
    implementation("androidx.activity:activity:1.8.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")
}
