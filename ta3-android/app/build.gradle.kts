import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Monotonic version: number of commits touching ta3-android/ on the checked-out branch (CI needs a full-depth checkout). Local builds and CI
// builds of the same commit get the same number, and any later commit is higher, so `adb install -r` and the in-app
// updater never see a "downgrade". Override with -PversionCode=N / -PversionName=X.
fun gitCommitCount(): Int = try {
    val p = ProcessBuilder("git", "rev-list", "--count", "HEAD", "--", ".").directory(rootDir).redirectErrorStream(true).start()
    p.inputStream.bufferedReader().readText().trim().toInt().also { p.waitFor() }
} catch (e: Exception) { 1 }
val appVersionCode: Int = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: gitCommitCount()
val appVersionName: String = (project.findProperty("versionName") as String?) ?: "2.1.$appVersionCode"

android {
    namespace = "com.ta3.downloader"
    compileSdk = 36

    defaultConfig {
        // A copy for trying downloads without touching the real episodes: -PappId=com.ta3.downloader.copy (its files go to Download/<last part>;
        // add -PupdateUrl=http://127.0.0.1:1/none so that it doesn't update itself over the release)
        val copyId = project.findProperty("appId") as String?
        applicationId = copyId ?: "com.ta3.downloader"
        buildConfigField("String", "DOWNLOAD_SUBDIR", "\"${copyId?.substringAfterLast('.') ?: ""}\"")
        // an orange icon and its own name, so that the copy isn't taken for the app
        manifestPlaceholders["appIcon"] = if (copyId == null) "@mipmap/ic_launcher" else "@mipmap/ic_launcher_copy"
        manifestPlaceholders["appRoundIcon"] = if (copyId == null) "@mipmap/ic_launcher_round" else "@mipmap/ic_launcher_copy"
        manifestPlaceholders["appLabel"] = if (copyId == null) "@string/app_name" else "TEST TA3"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // TMDB key lives in (gitignored) local.properties as tmdb.api.key=...
        val localProps = Properties().apply {
            rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
        }
        // Where the app looks for its updates. To try an update without publishing one: -PupdateUrl=http://127.0.0.1:8099/latest
        // with `adb reverse` and a small server on the Mac.
        val updateUrl = project.findProperty("updateUrl") as String?
        buildConfigField("String", "UPDATE_URL", "\"${updateUrl ?: "https://api.github.com/repos/peterculak/ta3-bez-reklam/releases/latest"}\"")
        manifestPlaceholders["cleartext"] = if (updateUrl?.startsWith("http://") == true) "true" else "false"
        buildConfigField("String", "TMDB_API_KEY", "\"${localProps.getProperty("tmdb.api.key", "")}\"")

        // ndk.abiFilters ensures native libs extract to nativeLibraryDir correctly
        ndk {
            abiFilters.add("arm64-v8a")
        }
    }

    // CI passes the keystore explicitly (CI_KEYSTORE); locally the release build keeps using the debug key, which is the
    // key the app on the phone is signed with. Both MUST be the same key, or Android rejects updates.
    signingConfigs {
        System.getenv("CI_KEYSTORE")?.let { path ->
            create("ci") {
                storeFile = file(path)
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("ci") ?: signingConfigs.getByName("debug")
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

    kotlin {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11) }
    }

    lint {
        // this check of an older lint breaks on Kotlin 2.3 (the app has no LiveData)
        disable += "NullSafeMutableLiveData"
    }

    testOptions {
        // android.util.Log (used by AppLogger) returns defaults in plain JVM unit tests instead of throwing
        unitTests.isReturnDefaultValues = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packagingOptions {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

composeCompiler {
    // only for reading minified stack traces; it can't read the Gemma library's newer classes
    includeComposeMappingFile.set(false)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.icons.extended)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.jsoup)
    implementation(libs.workmanager.ktx)
    implementation(libs.gson)
    implementation(libs.ffmpeg.kit.https)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.swiperefresh)   // the arc of its spinner (RefreshDisc)
    implementation(libs.newpipe.extractor)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    implementation(libs.media3.ui)
    implementation(libs.media3.hls)
    implementation(libs.media3.dash)
    implementation(libs.cast.framework)
    implementation(libs.androidx.mediarouter)
    implementation(libs.code.scanner)   // reads the TV's QR code (RaspberryCard); Google's own screen, no camera permission
    implementation(libs.calvin.reorderable)
    implementation(libs.litertlm)   // Gemma on the phone, for cutting recordings (CutAi)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.uiautomator)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}

// LIVE_TESTS toggles network tests (see NewPipeTest); make it an input so cached results never mask it.
tasks.withType<Test>().configureEach {
    inputs.property("liveTests", providers.environmentVariable("LIVE_TESTS").orElse(""))
}
