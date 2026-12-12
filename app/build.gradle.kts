import java.util.Base64
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

/** Release signing comes from the gitignored keystore.properties. Without it, release builds come out unsigned. */
val releaseKeys = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { file ->
    Properties().apply { file.inputStream().use { load(it) } }
}

/**
 * CI hands the values over as secrets, and a secret copied with a trailing newline is still a
 * "valid" string that fails much later with a confusing keytool error. Trim, then treat empty as
 * absent so a half-configured key falls back to an unsigned build instead of a broken one.
 */
fun ciEnv(name: String): String? = System.getenv(name)?.trim()?.takeIf { it.isNotEmpty() }

/**
 * The same release key, handed to CI base64-encoded.
 *
 * It has to be *this* key: Android refuses to install a release APK over an existing one signed by
 * a different certificate (INSTALL_FAILED_UPDATE_INCOMPATIBLE), so a CI-only key would break every
 * update for everyone. When the secret isn't configured the release build still runs -- it just
 * comes out unsigned, which still proves the release variant compiles.
 */
val ciKeystore: File? = ciEnv("AABRIDGE_KEYSTORE_BASE64")?.let { encoded ->
    File(rootProject.layout.buildDirectory.get().asFile, "ci-release.keystore").apply {
        if (!isFile || length() == 0L) {
            parentFile?.mkdirs()
            writeBytes(Base64.getMimeDecoder().decode(encoded))
        }
    }
}

/** Short commit this build was made from, written to the diagnostic log. */
fun gitSha(): String = runCatching {
    providers.exec { commandLine("git", "rev-parse", "--short=10", "HEAD") }.standardOutput.asText.get().trim()
}.getOrDefault("unknown")

/**
 * Version stamped into BuildConfig and into the release tag, so both come from one place.
 * `-PversionCode=…` / `-PversionName=…` let CI stamp a release without editing this file.
 */
val appVersionCode: Int = providers.gradleProperty("versionCode").orNull?.toIntOrNull() ?: 26
val appVersionName: String = providers.gradleProperty("versionName").orNull ?: "1.5.9"

/**
 * Where the in-app update check looks for releases.
 *
 * Build-time values, not constants, so moving the project to another repository does not need a new
 * APK: CI passes `-PupdateOwner=… -PupdateRepo=…`, or a fork's own workflow does. The default is
 * this repository, because that is where the APKs are published from.
 */
val updateOwner: String = providers.gradleProperty("updateOwner").orNull?.takeIf { it.isNotBlank() } ?: "theicemannn-bit"
val updateRepo: String = providers.gradleProperty("updateRepo").orNull?.takeIf { it.isNotBlank() } ?: "AA-Bridge"

android {
    namespace = "dev.caraalink"
    compileSdk = 34

    defaultConfig {
        applicationId = "io.github.alimorgaan.aabridge"
        minSdk = 29
        targetSdk = 34
        versionCode = appVersionCode
        versionName = appVersionName
        buildConfigField("String", "GIT_SHA", "\"${gitSha()}\"")
        buildConfigField("String", "UPDATE_OWNER", "\"$updateOwner\"")
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }

    signingConfigs {
        // Committed on purpose (see .gitignore) so every debug build --
        // local, CI, anyone's machine -- signs with the same key. Without
        // this, each environment's auto-generated ~/.android/debug.keystore
        // differs, so swapping a locally-built APK for a CI-built one (or
        // vice versa) fails to install with INSTALL_FAILED_UPDATE_INCOMPATIBLE.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseKeys != null) create("release") {
            storeFile = file(releaseKeys.getProperty("storeFile"))
            storePassword = releaseKeys.getProperty("storePassword")
            keyAlias = releaseKeys.getProperty("keyAlias")
            keyPassword = releaseKeys.getProperty("keyPassword")
        } else if (ciKeystore != null) create("release") {
            // Same key, from the CI secrets instead of the local properties file.
            storeFile = ciKeystore
            storePassword = ciEnv("AABRIDGE_KEYSTORE_PASSWORD")
            keyAlias = ciEnv("AABRIDGE_KEY_ALIAS")
            keyPassword = ciEnv("AABRIDGE_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

/** `./gradlew -q :app:printVersion` -- release.yml reads the version and code from here, one source. */
tasks.register("printVersion") {
    doLast { println("$appVersionName $appVersionCode") }
}

dependencies {
    implementation(project(":protocol"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("com.google.android.material:material:1.12.0")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.9.0")
    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.mockito:mockito-core:5.11.0")
}
