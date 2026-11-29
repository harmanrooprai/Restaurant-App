import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Replaces the deprecated android.kotlinOptions block.
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

/**
 * Upload signing details, read from a file that is deliberately not in version control.
 *
 * Absent on a fresh clone and on CI, which is why every use below is conditional: the
 * project still builds and tests without it, and only `bundleRelease` needs it. The keys
 * expected are storeFile, storePassword, keyAlias and keyPassword.
 */
val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use(::load)
}
val hasUploadKey = keystoreProperties.getProperty("storeFile") != null

android {
    namespace = "app.restaurantfinder"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.restaurantfinder"
        minSdk = 26
        // Play requires new submissions to target API 36. Raising this opts the app in to
        // every behaviour change up to Android 16 at once, so it needs a pass over the
        // whole app on a current device rather than only a green build.
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    signingConfigs {
        if (hasUploadKey) {
            create("upload") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Left unsigned when there is no keystore, rather than failing the build, so
            // that a clone without the signing file can still verify a release build
            // compiles. An unsigned bundle is rejected at upload, not silently accepted.
            if (hasUploadKey) {
                signingConfig = signingConfigs.getByName("upload")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.activity.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.navigation.compose)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.coroutines.android)
    implementation(libs.osmdroid)

    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    // runTest skips the Nominatim throttle delay virtually; runBlocking would really
    // sleep 1.1s per lookup under test.
    testImplementation(libs.coroutines.test)
    testImplementation(libs.sqlite.jdbc)
    // android.jar stubs org.json in unit tests, so every JSONObject call would throw
    // "not mocked". This puts a real implementation on the test classpath.
    testImplementation(libs.json.jvm)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.espresso.core)
}
