plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.chaquopy)
}

val syncPythonCore = tasks.register<Sync>("syncPythonCore") {
    from(rootProject.file("../src")) {
        exclude("app/static/**")
        exclude("app/server.py")
        exclude("**/__pycache__/**")
        exclude("**/*.pyc")
    }
    into(layout.buildDirectory.dir("generated/python/src"))
}

val targetAbiProp = (findProperty("targetAbi") as String?)?.trim().orEmpty()
val activeAbis = when (targetAbiProp.lowercase()) {
    "all", "universal" -> listOf("arm64-v8a", "x86_64")
    "x86_64" -> listOf("x86_64")
    "" -> listOf("arm64-v8a")
    else -> targetAbiProp.split(",").map { it.trim() }.filter { it.isNotEmpty() }
}

android {
    namespace = "com.aenua.lightsout.xr"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.aenua.lightsout.xr"
        minSdk = 35
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            // Default to arm64-v8a for fast PICO headset iteration; pass -PtargetAbi=all (or x86_64) for PC Emulator
            abiFilters += activeAbis
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
    }
    androidResources {
        noCompress += listOf(".bundle", ".glb", ".ktx", ".usdz")
    }
}

chaquopy {
    defaultConfig {
        version = "3.12"
        pip {
            install("certifi")
            install("python-dotenv")
            install("httpx")
        }
    }
    sourceSets {
        getByName("main") {
            srcDir(layout.buildDirectory.dir("generated/python"))
        }
    }
}

tasks.configureEach {
    if (name != "syncPythonCore" && (name == "preBuild" || name.contains("Python", ignoreCase = true))) {
        dependsOn(syncPythonCore)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.spatial.bom))
    implementation(libs.spatial.core)
    implementation(libs.spatial.foundation)
    implementation(libs.spatial.ui.platform)
    implementation(libs.spatial.ui.foundation)
    implementation(libs.spatial.ui.design)
    implementation(libs.spatial.ui.sense)
    implementation(libs.spatial.ui.tracking)
    implementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appcompat)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    debugImplementation(libs.androidx.ui.tooling.preview)
}

configurations.all {
    resolutionStrategy {
        exclude("androidx.compose.ui", "ui")
        exclude("androidx.compose.ui", "ui-graphics")
        exclude("androidx.compose.ui", "ui-text")
        exclude("androidx.compose.foundation", "foundation")
    }
}
