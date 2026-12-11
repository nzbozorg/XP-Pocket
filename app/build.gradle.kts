plugins { id("com.android.application") version "8.7.3"; id("org.jetbrains.kotlin.android") version "2.0.21"; id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" }
android {
    namespace = "dev.xppocket"
    compileSdk = 35
    buildToolsVersion = "35.0.0"
    defaultConfig { applicationId = "dev.xppocket"; minSdk = 29; testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"; targetSdk = 35; versionCode = 1; versionName = "0.1"; ndk { abiFilters += "arm64-v8a" } }
    buildFeatures { compose = true }
    packaging {
        jniLibs.useLegacyPackaging = true
        // These are executable PIEs named .so for APK extraction; preserve their ELF layout.
        jniLibs.keepDebugSymbols += "**/lib*.so"
    }
}
dependencies {
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.material3:material3:1.3.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
