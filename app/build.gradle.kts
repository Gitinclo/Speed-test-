import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import java.io.File

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
  alias(libs.plugins.kotlin.serialization)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.pulsenet.kxwrmq"
    minSdk = 26
    targetSdk = 36
    versionCode = 1
    versionName = "1.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    resourceConfigurations += listOf("en")
  }

  packaging {
    jniLibs {
      // 16 KB page-size alignment & zero-copy mmap without extracting duplicate .so files to ROM
      useLegacyPackaging = false
    }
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
      isMinifyEnabled = true
      isShrinkResources = true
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
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all {
        val robolectricSubpath =
          ".m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7"
        val candidateDirs = buildList {
          System.getenv("ROBOLECTRIC_OFFLINE_DIR")?.takeIf { it.isNotBlank() }?.let { add(file(it)) }
          System.getProperty("user.home")?.takeIf { it.isNotBlank() }?.let {
            add(file("$it/$robolectricSubpath"))
          }
          file("/home").listFiles()?.filter { dir -> dir.isDirectory }?.forEach { homeDir ->
            add(homeDir.resolve(robolectricSubpath))
          }
        }
        val cachedSdkDir = candidateDirs.firstOrNull { dir -> dir.exists() }
        if (cachedSdkDir != null) {
          it.systemProperty("robolectric.offline", "true")
          it.systemProperty("robolectric.dependency.dir", cachedSdkDir.absolutePath)
        }
      }
    }
  }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

ksp {
  arg("room.schemaLocation", "$projectDir/schemas")
  arg("room.incremental", "true")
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
  implementation(platform(libs.firebase.bom))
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
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.work.runtime.ktx)
  // implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  implementation(libs.firebase.auth)
  implementation(libs.androidx.credentials)
  implementation(libs.androidx.credentials.play.services)
  implementation(libs.googleid)
  implementation(libs.firebase.appcheck.recaptcha)
  debugImplementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.kotlinx.serialization.json)
  // implementation(libs.logging.interceptor)
  // Removed moshi-kotlin + kotlin-reflect (~2.5 MB DEX & reflection RAM savings); migrated to kotlinx.serialization
  // implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  implementation(libs.play.billing.ktx)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)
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
  // "ksp"(libs.moshi.kotlin.codegen)
}

val verifyReleaseSigningEnv by tasks.registering {
  group = "verification"
  description = "Validates release keystore and signing environment variables before assembling signed release artifacts."
  val defaultKeystorePath = rootProject.layout.projectDirectory.file("my-upload-key.jks").asFile.absolutePath
  val keystorePathProvider = providers.environmentVariable("KEYSTORE_PATH")
  val storePasswordProvider = providers.environmentVariable("STORE_PASSWORD")
  val keyPasswordProvider = providers.environmentVariable("KEY_PASSWORD")
  doLast {
    val missing = mutableListOf<String>()
    val keystorePath = keystorePathProvider.orNull?.takeIf { it.isNotBlank() } ?: defaultKeystorePath
    if (!File(keystorePath).exists()) {
      missing.add("KEYSTORE_PATH (keystore not found at $keystorePath)")
    }
    if (storePasswordProvider.orNull.isNullOrBlank()) {
      missing.add("STORE_PASSWORD")
    }
    if (keyPasswordProvider.orNull.isNullOrBlank()) {
      missing.add("KEY_PASSWORD")
    }
    if (missing.isNotEmpty()) {
      throw GradleException(
        "Signed release build blocked — missing required signing configuration: ${missing.joinToString(", ")}. " +
          "Supply KEYSTORE_PATH, STORE_PASSWORD, and KEY_PASSWORD via CI secrets."
      )
    }
  }
}

val verifyReleaseFirebaseConfig by tasks.registering {
  group = "verification"
  description = "Fails closed during signed release packaging if a real, package-matched google-services.json is missing."
  val rootDirFile = rootProject.layout.projectDirectory.asFile
  val releaseGoogleServices = layout.projectDirectory.file("src/release/google-services.json").asFile
  val defaultGoogleServices = layout.projectDirectory.file("google-services.json").asFile
  val expectedAppId = android.defaultConfig.applicationId ?: ""
  doLast {
    val configFile = when {
      releaseGoogleServices.exists() -> releaseGoogleServices
      defaultGoogleServices.exists() -> defaultGoogleServices
      else -> null
    }
    if (configFile == null) {
      throw GradleException(
        "Release build blocked — missing Firebase configuration. Provide app/src/release/google-services.json " +
          "(preferred for release/debug project isolation) or app/google-services.json via managed CI secrets."
      )
    }
    val raw = configFile.readText()
    val projectIdMatch = Regex("\"project_id\"\\s*:\\s*\"([^\"]+)\"").find(raw)
    val projectId = projectIdMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
    if (projectId.isBlank() || projectId.equals("remixed-project-id", ignoreCase = true) || projectId.startsWith("demo-")) {
      throw GradleException(
        "Release build blocked — ${configFile.relativeTo(rootDirFile)} has a missing or placeholder project_id ('$projectId')."
      )
    }
    if (expectedAppId.isNotBlank() && !raw.contains("\"$expectedAppId\"")) {
      throw GradleException(
        "Release build blocked — ${configFile.relativeTo(rootDirFile)} does not declare Android package '$expectedAppId'."
      )
    }
  }
}

tasks.configureEach {
  if (name == "assembleRelease" || name == "bundleRelease") {
    dependsOn(verifyReleaseSigningEnv, verifyReleaseFirebaseConfig)
  }
}
