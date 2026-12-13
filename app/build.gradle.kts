plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Optional: `./gradlew :app:recordPaparazziDebug -Ppaparazzi` renders landscape screenshots of the pixel UI on the JVM.
val withPaparazzi = providers.gradleProperty("paparazzi").isPresent
if (withPaparazzi) apply(plugin = "app.cash.paparazzi")

// Version: CS_VERSION_CODE / CS_VERSION_NAME from CI, else derived from git (commit count) so updates always go up.
val gitCommitCount: Int = runCatching {
    val p = ProcessBuilder("git", "rev-list", "--count", "HEAD").directory(rootDir).redirectErrorStream(true).start()
    p.inputStream.bufferedReader().readText().trim().toInt().also { p.waitFor() }
}.getOrDefault(1)
// Base offset raised to 1020 after resetting past excluded builds 83-95 so updates install cleanly over every earlier APK.
val appVersionCode: Int = System.getenv("CS_VERSION_CODE")?.toIntOrNull() ?: (2000 + gitCommitCount)
val appVersionName: String = System.getenv("CS_VERSION_NAME")?.takeIf { it.isNotBlank() } ?: "1.0"   // fixed while in development (the owner asked not to bump it); versionCode still rises every build

// The CS host agent jar (built by :hostagent) ships as an asset; the launcher copies it out and starts the game with it.
evaluationDependsOn(":hostagent")
abstract class CopyHostAgent : DefaultTask() {
    @get:InputFiles abstract val agentJar: ConfigurableFileCollection
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @TaskAction fun copy() {
        val out = outputDir.get().asFile.resolve("hostagent")
        out.deleteRecursively(); out.mkdirs()
        agentJar.singleFile.copyTo(out.resolve("cs-host-agent.jar"), overwrite = true)
    }
}
val copyHostAgent = tasks.register<CopyHostAgent>("copyHostAgent") {
    agentJar.from(project(":hostagent").tasks.named("shadowJar"))
}

android {
    if (withPaparazzi) sourceSets["test"].java.srcDir("src/screenshotTest/kotlin")
    namespace = "pro.cslauncher.app"
    compileSdk = 34
    ndkVersion = "26.3.11579264"

    defaultConfig {
        applicationId = "pro.cslauncher.x"
        minSdk = 26
        targetSdk = 34
        // Every CI build gets a higher versionCode (installs as an update); local builds use the commit count.
        versionCode = appVersionCode
        versionName = appVersionName
        // No provider credentials are embedded in the public source or APK. Users can enter their own keys in Settings.
        buildConfigField("String", "CURSEFORGE_KEY", "\"\"")
        buildConfigField("String", "CONTROLS_API_KEY", "\"\"")
        // Ship both 64-bit and 32-bit ARM native libraries. Optional GPU drivers may remain arm64-only.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        externalNativeBuild { cmake { arguments += listOf("-DANDROID_STL=none") } }
    }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    signingConfigs {
        // Debug signing uses the Android plugin's local, generated debug key, never a checked-in key.
        // Release builds require a separately configured private keystore.
        create("release") {
            val ks = System.getenv("CS_RELEASE_KEYSTORE")?.takeIf { it.isNotBlank() && file(it).isFile }
            storeFile = ks?.let { file(it) }
            storePassword = System.getenv("CS_RELEASE_STORE_PASSWORD")
            keyAlias = System.getenv("CS_RELEASE_KEY_ALIAS")
            keyPassword = System.getenv("CS_RELEASE_KEY_PASSWORD") ?: System.getenv("CS_RELEASE_STORE_PASSWORD")
            enableV2Signing = true; enableV3Signing = true   // v1 is ignored for minSdk 26 (Android 7+ verifies v2/v3)
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            // No R8: JNI code (Discord SDK, the game bridge, LWJGL glue) looks up Java classes and methods by name.
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        // libcsglfw.so must exist as a real file: the game's LWJGL loads it by absolute path.
        jniLibs { useLegacyPackaging = true }
        resources {
            excludes += listOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/*.kotlin_module",
            )
        }
    }
    // Bundled runtimes (.tar.xz) and component packs (.zip) are already compressed; store them as-is.
    androidResources { noCompress += listOf("xz", "zip") }
    lint { abortOnError = false; checkReleaseBuilds = false }
}

androidComponents {
    onVariants { v -> v.sources.assets?.addGeneratedSourceDirectory(copyHostAgent, CopyHostAgent::outputDir) }
}

dependencies {
    implementation(project(":core"))
    // Discord Social SDK (Rich Presence through the installed Discord app; libdiscord_partner_sdk.so + Java glue).
    implementation(files("libs/discord_partner_sdk.aar"))
    implementation(platform("androidx.compose:compose-bom:2024.09.02"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")
    // Chrome Custom Tabs: the Microsoft sign-in page opens in a real browser tab (never an embedded
    // WebView), which is the flow Microsoft requires for OAuth on Android.
    implementation("androidx.browser:browser:1.8.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-gif:2.7.0")
    // CS Plus control buttons support PNG/WebP/GIF and SVG foreground assets.
    implementation("com.caverock:androidsvg-aar:1.4")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.0.4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
}

// Guards against Java 11+ APIs that compile against the JDK but are absent from Android's class library at minSdk
// (e.g. Files.readString, Stream.toList) — such calls would only fail at runtime with NoSuchMethodError.
val checkRegexIcu by tasks.registering(Exec::class) {
    group = "verification"
    description = "Flags regex literals that the JDK accepts but Android's ICU regex engine rejects (e.g. a bare '}')"
    commandLine("python3", rootProject.file("tools/check_regex_icu.py").path,
        rootProject.file("core/src/main").path, file("src/main").path)
}
val checkAndroidApi by tasks.registering(Exec::class) {
    group = "verification"
    description = "Checks :core and :app bytecode against the SDK's api-versions.xml for minSdk"
    dependsOn(":core:jar", "compileDebugKotlin", checkRegexIcu)
    val sdk = android.sdkDirectory
    val minSdk = android.defaultConfig.minSdk!!
    commandLine("python3", rootProject.file("tools/check_android_api.py").path,
        "$sdk/platforms/android-${android.compileSdk}/data/api-versions.xml", "$minSdk",
        project(":core").layout.buildDirectory.dir("classes/kotlin/main").get().asFile.path,
        layout.buildDirectory.dir("tmp/kotlin-classes/debug").get().asFile.path)
}
tasks.named("check") { dependsOn(checkAndroidApi) }
