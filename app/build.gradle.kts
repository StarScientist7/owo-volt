import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// release key lives OUTSIDE the repo: ~/.android-keys/owo-volt.properties
// (storeFile=..., storePassword=..., keyAlias=..., keyPassword=...)
val keyProps = Properties().apply {
    val f = file(System.getProperty("user.home") + "/.android-keys/owo-volt.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
android {
    namespace = "com.owo.volt"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.owo.volt"
        minSdk = 29
        targetSdk = 34
        versionCode = 12
        versionName = "2.1.1"
    }
    signingConfigs {
        if (keyProps.containsKey("storeFile")) create("release") {
            storeFile = file(keyProps.getProperty("storeFile"))
            storePassword = keyProps.getProperty("storePassword")
            keyAlias = keyProps.getProperty("keyAlias")
            keyPassword = keyProps.getProperty("keyPassword")
        }
    }
    buildFeatures { buildConfig = true }
    buildTypes { release {
        isMinifyEnabled = false
        signingConfigs.findByName("release")?.let { signingConfig = it }
    }
    // test copy (com.owo.volt.test) sits beside the real app; only it accepts the OWO test hook
    debug { applicationIdSuffix = ".test"; versionNameSuffix = "-test" } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    // anti-theft camera (Google's official camera library)
    val camerax = "1.3.4"
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-video:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("androidx.activity:activity-ktx:1.8.2")
}
