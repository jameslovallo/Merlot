import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import merlot.BundleRuntimeTask
import java.io.File

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

// Latest in-app runtime packages. Override any of them with -Pmerlot.pkg.<id>=<url>.
val runtimePackages = listOf(
  mapOf(
    "id" to "wine",
    "title" to "Proton ARM64EC (Wine + WoW64)",
    "url" to (providers.gradleProperty("merlot.pkg.wine").orNull
      ?: "https://github.com/GameNative/proton-wine/releases/download/proton-11.0-3-20261222/proton-11.0-3-arm64ec.wcp"),
    "fileName" to "proton-arm64ec.wcp"
  ),
  mapOf(
    "id" to "fexcore",
    "title" to "FEXCore (x86-64 WoW64 CPU)",
    "url" to (providers.gradleProperty("merlot.pkg.fexcore").orNull
      ?: "https://downloads.gamenative.app/FEXCore-2609.wcp"),
    "fileName" to "fexcore.wcp"
  ),
  mapOf(
    "id" to "wowbox64",
    "title" to "WowBox64 (x86 WoW64 CPU)",
    "url" to (providers.gradleProperty("merlot.pkg.wowbox64").orNull
      ?: "https://downloads.gamenative.app/Wowbox64-0.4.4.wcp"),
    "fileName" to "wowbox64.wcp"
  ),
  mapOf(
    "id" to "box64",
    "title" to "Box64",
    "url" to (providers.gradleProperty("merlot.pkg.box64").orNull
      ?: "https://downloads.gamenative.app/box64-0.4.4.wcp"),
    "fileName" to "box64.wcp"
  ),
  mapOf(
    "id" to "dxvk",
    "title" to "DXVK (D3D9-11 to Vulkan)",
    "url" to (providers.gradleProperty("merlot.pkg.dxvk").orNull
      ?: "https://downloads.gamenative.app/dxwrapper/dxvk-3.2.1-gn2-arm64ec.wcp"),
    "fileName" to "dxvk-arm64ec.wcp"
  ),
  mapOf(
    "id" to "vkd3d",
    "title" to "VKD3D-Proton (D3D12 to Vulkan)",
    "url" to (providers.gradleProperty("merlot.pkg.vkd3d").orNull
      ?: "https://downloads.gamenative.app/dxwrapper/vkd3d-proton-3.2-arm64ec.wcp"),
    "fileName" to "vkd3d-arm64ec.wcp"
  )
)

// Bionic X11 client libraries from Termux that Wine's winex11.so needs at run time.
val x11TermuxPackages = listOf(
  "libx11",
  "libxext",
  "libxcb",
  "libxau",
  "libxdmcp",
  "libandroid-support",
  "libxfixes",
  "libxrender",
  "libxrandr",
  "libxcursor",
  "libxi"
)
val termuxRepoBaseUrl = "https://packages-cf.termux.dev/apt/termux-main"
val termuxPackagesIndexUrl = "$termuxRepoBaseUrl/dists/stable/main/binary-aarch64/Packages"

val runtimeGenDir = layout.buildDirectory.dir("generated/merlotRuntime")
val runtimeCacheDir = rootProject.layout.buildDirectory.dir("merlot-runtime-cache")

val bundleRuntimePackages = tasks.register<BundleRuntimeTask>("bundleRuntimePackages") {
  group = "merlot"
  description = "Downloads the latest runtime packages and bundles them as jniLibs and assets."
  packageIds.set(runtimePackages.map { it.getValue("id") })
  packageTitles.set(runtimePackages.map { it.getValue("title") })
  packageUrls.set(runtimePackages.map { it.getValue("url") })
  packageFileNames.set(runtimePackages.map { it.getValue("fileName") })
  cacheDir.set(runtimeCacheDir)
  outputDir.set(runtimeGenDir)
  termuxPackages.set(x11TermuxPackages)
  termuxRepoUrl.set(termuxRepoBaseUrl)
  termuxIndexUrl.set(termuxPackagesIndexUrl)
}

tasks.named("preBuild") {
  dependsOn(bundleRuntimePackages)
}

android {
  namespace = "com.example"
  compileSdk { version = release(37) { minorApiLevel = 0 } }
  ndkVersion = "27.2.12479018"

  defaultConfig {
    applicationId = "com.aistudio.merlot.pxg3vk"
    minSdk = 24
    targetSdk = 37
    versionCode = 1
    versionName = "1.0"

    ndk {
      abiFilters += "arm64-v8a"
    }

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  externalNativeBuild {
    cmake {
      // Winlator-derived in-app X server native helpers (cursor, 2D ops, socket loop).
      path = file("src/main/cpp/winlator/CMakeLists.txt")
      version = "3.22.1"
    }
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }

  sourceSets["main"].assets.srcDir(File(runtimeGenDir.get().asFile, "assets"))
  sourceSets["main"].jniLibs.srcDir(File(runtimeGenDir.get().asFile, "jniLibs"))

  packaging {
    jniLibs {
      // Bundled Wine / Box64 / PRoot payloads are shipped as lib*.so so Android extracts them
      // into nativeLibraryDir, where the app is allowed to execute them.
      useLegacyPackaging = true
      keepDebugSymbols += "**/*.so"
    }
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  // implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.logging.interceptor)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
}
