plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Sentry DSN is a public client key (it ships inside every APK), not a password.
// Paste Henry's Sentry Android project DSN here once and every build - CI and
// local builds by any AI - will send crash logs to his Sentry automatically.
// A -PsentryDsn=... property or SENTRY_DSN env var still overrides it.
val defaultSentryDsn = ""
val sentryDsn: String = (project.findProperty("sentryDsn") as? String)
    ?: System.getenv("SENTRY_DSN")
    ?: defaultSentryDsn

android {
    namespace = "com.example.fakegps"
    compileSdk = 33
    buildToolsVersion = "34.0.0"

    defaultConfig {
        applicationId = "com.example.fakegps"
        minSdk = 24
        targetSdk = 33
        versionCode = 41
        versionName = "1.8.31"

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
}
