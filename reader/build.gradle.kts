plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "br.com.pythoteca.experimental.reader"
    compileSdk = 35
    buildTypes {
        create("externalSigning") {
            initWith(getByName("debug"))
            signingConfig = null
            matchingFallbacks += listOf("debug")
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
    }
    defaultConfig {
        testInstrumentationRunner = "br.com.pythoteca.experimental.reader.ProtocolTest"
        applicationId = "br.com.pythoteca.experimental.reader"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.0.1-experiment"
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { jvmToolchain(17) }
dependencies {
    implementation(project(":protocol"))
    implementation("com.squareup.okhttp3:okhttp:4.12.1")
    androidTestImplementation("com.squareup.okhttp3:okhttp-tls:4.12.1")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.1")
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
}
