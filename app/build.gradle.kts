import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

fun propOrEnv(key: String, default: String = ""): String =
    localProps.getProperty(key)?.takeIf { it.isNotBlank() }
        ?: System.getenv(key)?.takeIf { it.isNotBlank() }
        ?: default

val pasteDecryptionKey: String =
    propOrEnv("PASTE_DECRYPTION_KEY", "3noFbcyINf7d3Eh6WSCK4jp+D9SJ6PEm0N3EE0CzYkE=")

val licenseApiBaseUrl: String =
    propOrEnv("VEYRA_LICENSE_API_URL", "https://veyra-license-api.astrova-khalil.workers.dev/")

val githubReleasesOwner: String = propOrEnv("VEYRA_GITHUB_OWNER", "khalil4ever")
val githubReleasesRepo: String = propOrEnv("VEYRA_GITHUB_REPO", "VeyraVPN")

val releaseKeystorePath: String = propOrEnv("VEYRA_KEYSTORE_PATH")
val releaseKeyAlias: String = propOrEnv("VEYRA_KEY_ALIAS", "veyravpn")
val releaseStorePassword: String = propOrEnv("VEYRA_STORE_PASSWORD")
val releaseKeyPassword: String = propOrEnv("VEYRA_KEY_PASSWORD")

android {
    namespace = "com.example"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.khalil4ever.veyravpn"
        minSdk = 24
        targetSdk = 36
        versionCode = 11
        versionName = "1.2.7"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "PASTE_DECRYPTION_KEY", "\"$pasteDecryptionKey\"")
        buildConfigField("String", "LICENSE_API_BASE_URL", "\"$licenseApiBaseUrl\"")
        buildConfigField("String", "GITHUB_RELEASES_OWNER", "\"$githubReleasesOwner\"")
        buildConfigField("String", "GITHUB_RELEASES_REPO", "\"$githubReleasesRepo\"")
    }

    signingConfigs {
        if (releaseKeystorePath.isNotBlank() && file(releaseKeystorePath).exists()) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfigs.findByName("release")?.let {
                signingConfig = it
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3:1.3.0")
    implementation("androidx.compose.material:material-icons-core:1.7.0")
    implementation("androidx.compose.material:material-icons-extended:1.7.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    implementation("androidx.navigation:navigation-compose:2.8.9")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // Networking & JSON
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-moshi:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.moshi:moshi:1.15.1")
    implementation("com.squareup.moshi:moshi-kotlin:1.15.1")

    // SSH-WS tunneling (preserved from ZedVPN)
    implementation("com.github.mwiede:jsch:0.2.21")

    // Unit testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}
