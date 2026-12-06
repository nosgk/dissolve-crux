import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val targetAbis: List<String> = providers.gradleProperty("targetAbis")
    .orNull
    ?.split(",")
    ?.map { it.trim() }
    ?.filter { it.isNotEmpty() }
    ?: listOf("arm64-v8a")

android {
    namespace = "com.dissolvecrux.app"
    compileSdk = 37
    buildToolsVersion = "36.0.0"
    ndkVersion = "27.1.12297006"

    defaultConfig {
        applicationId = "com.dissolvecrux.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += targetAbis
        }

        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++20", "-Wall", "-Wextra", "-O3")
                arguments += listOf("-DANDROID_STL=c++_shared")
            }
        }
    }

    signingConfigs {
        val envKsPath = System.getenv("KEYSTORE_PATH")
        val envStorePass = System.getenv("STORE_PASSWORD")
        val envAlias = System.getenv("KEY_ALIAS")
        val envKeyPass = System.getenv("KEY_PASSWORD")

        val localPropsFile = rootProject.file("keystore.properties")
        val localProps = Properties().apply {
            if (localPropsFile.exists()) {
                localPropsFile.inputStream().use { load(it) }
            }
        }

        val ksFile = when {
            !envKsPath.isNullOrBlank() -> file(envKsPath)
            !localProps.getProperty("storeFile").isNullOrBlank() ->
                rootProject.file(localProps.getProperty("storeFile"))
            else -> null
        }
        val resolvedStorePass = envStorePass?.takeIf { it.isNotBlank() }
            ?: localProps.getProperty("storePassword")
        val resolvedAlias = envAlias?.takeIf { it.isNotBlank() }
            ?: localProps.getProperty("keyAlias")
        val resolvedKeyPass = envKeyPass?.takeIf { it.isNotBlank() }
            ?: localProps.getProperty("keyPassword")

        if (
            ksFile != null &&
            ksFile.exists() &&
            !resolvedStorePass.isNullOrBlank() &&
            !resolvedAlias.isNullOrBlank() &&
            !resolvedKeyPass.isNullOrBlank()
        ) {
            create("release") {
                storeFile = ksFile
                storePassword = resolvedStorePass
                keyAlias = resolvedAlias
                keyPassword = resolvedKeyPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        prefab = true
        buildConfig = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    androidResources {
        noCompress += listOf("ogg", "glb", "ktx", "ktx2", "filamat")
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            pickFirsts += "**/libc++_shared.so"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.google.oboe)

    implementation(libs.filament.android)
    implementation(libs.filament.gltfio)
    implementation(libs.filament.utils)
    implementation(libs.filament.filamat)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
