plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.shelt33r.fluxcharge"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.shelt33r.fluxcharge"
        minSdk = 28
        targetSdk = 35

        val ciRunNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
        val ciShortSha = System.getenv("GITHUB_SHA")?.take(7)
        val envVersionCode = System.getenv("FLUXCHARGE_VERSION_CODE")?.toIntOrNull()
        val envVersionName = System.getenv("FLUXCHARGE_VERSION_NAME")?.takeIf { it.isNotBlank() }

        versionCode = envVersionCode ?: ciRunNumber ?: 1
        versionName = envVersionName ?: when {
            ciRunNumber != null && ciShortSha != null -> "1.0.$ciRunNumber-$ciShortSha"
            ciRunNumber != null -> "1.0.$ciRunNumber"
            else -> "1.0.0-local"
        }

        vectorDrawables {
            useSupportLibrary = true
        }
        resourceConfigurations += listOf("en", "ru")
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("FLUXCHARGE_KEYSTORE_PATH")
            if (!keystorePath.isNullOrBlank()) {
                storeFile = file(keystorePath)
                storePassword = System.getenv("FLUXCHARGE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("FLUXCHARGE_KEY_ALIAS")
                keyPassword = System.getenv("FLUXCHARGE_KEY_PASSWORD")
            } else {
                val debugSigning = signingConfigs.getByName("debug")
                storeFile = debugSigning.storeFile
                storePassword = debugSigning.storePassword
                keyAlias = debugSigning.keyAlias
                keyPassword = debugSigning.keyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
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
        aidl = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/*.kotlin_module",
                "DebugProbesKt.bin"
            )
        }
    }
}

base {
    archivesName.set("FluxCharge-${android.defaultConfig.versionName}")
}

dependencies {
    compileOnly(project(":hidden-api-stub"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    debugImplementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.libsu.core)
    implementation(libs.libsu.service)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.hiddenapibypass)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
