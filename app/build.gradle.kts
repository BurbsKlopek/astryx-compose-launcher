plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

android {
  namespace = "com.astryxtv.composelauncher"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.astryxtv.composelauncher"
    minSdk = 26
    targetSdk = 35
    versionCode = 1
    versionName = "1.3.0"
  }

  signingConfigs {
    create("release") {
      val ksPath = (project.findProperty("ASTRYX_KEYSTORE_PATH") as? String)
        ?: System.getenv("ASTRYX_KEYSTORE_PATH")
      if (!ksPath.isNullOrBlank()) {
        storeFile = file(ksPath)
        storePassword = (project.findProperty("ASTRYX_KEYSTORE_PASSWORD") as? String)
          ?: System.getenv("ASTRYX_KEYSTORE_PASSWORD")
        keyAlias = (project.findProperty("ASTRYX_KEYSTORE_ALIAS") as? String)
          ?: System.getenv("ASTRYX_KEYSTORE_ALIAS")
        keyPassword = (project.findProperty("ASTRYX_KEYSTORE_PASSWORD") as? String)
          ?: System.getenv("ASTRYX_KEYSTORE_PASSWORD")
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
      val relSigning = signingConfigs.getByName("release")
      signingConfig = if (relSigning.storeFile != null) {
        relSigning
      } else {
        signingConfigs.getByName("debug")
      }
    }
    debug {
      isDebuggable = true
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    compose = true
    aidl = false
    buildConfig = false
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.kotlinx.serialization.json)

  debugImplementation(libs.androidx.compose.ui.tooling)
}
