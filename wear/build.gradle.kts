plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.finger.remote.wear"
    compileSdk = 34

    defaultConfig {
        // 시계-폰 데이터 통신(Wearable Data Layer)은 두 앱의 패키지명·서명이 같아야 동작
        applicationId = "com.finger.remote"
        minSdk = 30   // Wear OS 3 (갤럭시 워치4 이상)
        targetSdk = 34
        versionCode = 14
        versionName = "1.13"
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("com.google.android.gms:play-services-wearable:18.2.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
}
