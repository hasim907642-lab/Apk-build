plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.example.clonerx"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.example.clonerx"
        minSdk = 26
        targetSdk = 28   // low on purpose: fewer restrictions for virtual engines
        versionCode = 1
        versionName = "0.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:+")
    implementation("com.google.android.play:integrity:1.3.0")
}
