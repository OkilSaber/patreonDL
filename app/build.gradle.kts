plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Pointe l'app de debug vers un faux serveur : -PpatreonBaseUrl=http://10.0.2.2:8787
val debugBaseUrl = (findProperty("patreonBaseUrl") as String?) ?: "https://www.patreon.com"
val debugUpdateUrl = (findProperty("updateBaseUrl") as String?) ?: "https://api.github.com"

android {
    namespace = "com.patreondl.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.patreondl.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 5
        versionName = "0.3.0"
        buildConfigField("String", "PATREON_BASE_URL", "\"https://www.patreon.com\"")
        buildConfigField("String", "UPDATE_BASE_URL", "\"https://api.github.com\"")
    }

    buildTypes {
        debug {
            buildConfigField("String", "PATREON_BASE_URL", "\"$debugBaseUrl\"")
            buildConfigField("String", "UPDATE_BASE_URL", "\"$debugUpdateUrl\"")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    debugImplementation(libs.compose.tooling)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.runtime)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime)
    implementation(libs.datastore)
    implementation(libs.okhttp)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.android)
    implementation(libs.media3.transformer)
    implementation(libs.media3.hls)
    implementation(libs.media3.datasource)
    implementation(libs.media3.okhttp)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)
    implementation(libs.documentfile)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.coroutines.test)
}
