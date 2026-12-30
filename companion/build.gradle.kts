import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  id(libs.plugins.android.application.get().pluginId)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.ksp)
}

android {
  namespace = "io.github.senposage.wireguardtether.companion"
  compileSdk = libs.versions.compileSdk.get().toInt()
  compileSdkMinor = libs.versions.compileSdkMinor.get().toInt()
  defaultConfig {
    applicationId = "io.github.senposage.wireguardtether.companion"
    minSdk = libs.versions.minSdk.get().toInt()
    targetSdk = libs.versions.targetSdk.get().toInt()
    versionCode = 1
    versionName = "1.0.0"
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
    isCoreLibraryDesugaringEnabled = true
  }
  buildTypes {
    debug {
      applicationIdSuffix = ".dev"
      versionNameSuffix = "-dev"
    }
  }
  buildFeatures {
    buildConfig = true
    compose = true
  }
}

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_21 } }

dependencies {
  coreLibraryDesugaring(libs.android.desugar)
  implementation(project(":wireguard"))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.dataStore)
  implementation(libs.androidx.lifecycle.compose)
  implementation(libs.compose.material3)
  implementation(libs.dagger)
  ksp(libs.dagger.compiler)
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:${libs.versions.coroutines.get()}")
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
}
