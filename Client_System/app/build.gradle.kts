import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use {
        load(it)
    }
}

android {
    namespace = "com.cookandroid.photoviewer"
    compileSdk {
        version = release(37)
    }

    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        buildConfigField(
            "String",
            "PHOTO_API_TOKEN",
            "\"${localProperties.getProperty("PHOTO_API_TOKEN", "")}\""
        )
        buildConfigField(
            "String", "PHOTO_BASE_URL",
            "\"${localProperties.getProperty("PHOTO_BASE_URL", "http://10.0.2.2:8000").trimEnd('/')}\""
        )
        buildConfigField(
            "String", "PHONE_EDGE_URL",
            "\"${localProperties.getProperty("PHONE_EDGE_URL", "ws://10.0.2.2:8765")}\""
        )
        applicationId = "com.cookandroid.photoviewer"
        minSdk = 33
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.activity.ktx)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.camera:camera-camera2:1.5.3")
    implementation("androidx.camera:camera-lifecycle:1.5.3")
    implementation("androidx.camera:camera-view:1.5.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
