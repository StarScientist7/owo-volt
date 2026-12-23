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
    compileSdk = 36
    defaultConfig {
        // Play build: ./gradlew bundleRelease -Pplay=true (no self-updater, no install permission)
        buildConfigField("boolean", "PLAY", (project.findProperty("play") == "true").toString())
        applicationId = "com.owo.volt"
        minSdk = 29
        targetSdk = 36
        versionCode = 18
        versionName = "2.3.0"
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
    if (project.findProperty("play") == "true") sourceSets.getByName("release").manifest.srcFile("src/play/AndroidManifest.xml")
    // STAR rule: a Play build must NEVER become a website/GitHub APK
    if (project.findProperty("play") == "true") gradle.taskGraph.whenReady { if (allTasks.any { it.project == project && it.name.matches(Regex("package(Release|Debug)")) }) throw GradleException("Play builds are .aab only: run bundleRelease -Pplay=true. Website APKs come from a normal build.") }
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
    // Play warned: CameraX 1.3.4 pulls androidx.fragment 1.1.0 (outdated SDK). Pin a current one.
    implementation("androidx.fragment:fragment:1.8.5")
}
