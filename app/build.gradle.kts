plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "th.ogay.tasora"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.app.tasora"
        minSdk = 26
        targetSdk = 35
        versionCode = 26
        versionName = "1.1.0"
    }
    // The signing key comes from the environment (CI writes it from GitHub secrets), never from the repository.
    // With one fixed key, each new build installs over the last one without losing data.
    val keystore = System.getenv("TASORA_KEYSTORE")?.let { File(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = keystore
                storePassword = System.getenv("TASORA_STORE_PASS")
                keyAlias = System.getenv("TASORA_KEY_ALIAS")
                keyPassword = System.getenv("TASORA_KEY_PASS")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildTypes {
        release {
            // Shrinking stays off until it has been tried on a real phone.
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
        debug {
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
}
dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel:2.8.7")
    implementation("com.google.android.gms:play-services-auth:21.3.0")
}
