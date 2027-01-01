import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.easyexe"
    compileSdk = 35
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "dev.easyexe"
        minSdk = 26
        targetSdk = 35
        versionCode = 15
        versionName = "0.3.4"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging.jniLibs {
        // PackageManager must install the executable in nativeLibraryDir.
        useLegacyPackaging = true
        keepDebugSymbols += "**/libeasyexe_probe.so"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(17) }

// A freestanding executable, not a JNI library. The lib*.so name is for PackageManager.
abstract class CompileProbe : DefaultTask() {
    @get:InputFile abstract val source: RegularFileProperty
    @get:InputFile abstract val ndkRevision: RegularFileProperty
    @get:OutputDirectory abstract val nativeOutput: DirectoryProperty
    @get:OutputDirectory abstract val assetOutput: DirectoryProperty
    @get:Inject abstract val commands: ExecOperations

    @TaskAction fun compile() {
        val prebuilt = ndkRevision.get().asFile.parentFile.resolve("toolchains/llvm/prebuilt")
        val bin = prebuilt.listFiles().orEmpty().single { it.isDirectory }.resolve("bin")
        val clang = bin.resolve(if (bin.resolve("clang.exe").exists()) "clang.exe" else "clang")
        val elf = nativeOutput.file("arm64-v8a/libeasyexe_probe.so").get().asFile
        elf.parentFile.mkdirs()
        commands.exec {
            commandLine(clang, "--target=aarch64-linux-android26", "-nostdlib", "-fPIE",
                "-Wl,-pie,--no-dynamic-linker,-z,noexecstack,-z,max-page-size=16384,-s",
                source.get().asFile, "-o", elf)
        }
        val hash = MessageDigest.getInstance("SHA-256").digest(elf.readBytes())
            .joinToString("") { "%02x".format(it) }
        val manifest = assetOutput.file("easyexe-probe.properties").get().asFile
        manifest.parentFile.mkdirs()
        manifest.writeText("version=1\nsha256=$hash\n")
    }
}

// Optional offline distribution, prepared by experiments/wine/offline-apk.py.
val offlineRuntime = providers.gradleProperty("offlineRuntime").orNull
android.defaultConfig.buildConfigField("boolean", "OFFLINE_RUNTIME", (offlineRuntime != null).toString())
if (offlineRuntime != null) {
    android.buildTypes.getByName("debug").applicationIdSuffix = ".lab"
    val runtime = file(offlineRuntime)
    require(runtime.resolve("assets/graphics.zip").isFile)
    android.sourceSets.getByName("main").apply {
        assets.srcDir(runtime.resolve("assets"))
        jniLibs.srcDir(runtime.resolve("lib"))
    }
    android.packaging.jniLibs.keepDebugSymbols += setOf("**/libeasyexe_*.so", "**/libwine_*.so")
    android.androidResources.noCompress += "zip"
}

androidComponents.onVariants { variant ->
    val name = variant.name.replaceFirstChar { it.uppercase() }
    val task = tasks.register<CompileProbe>("compile${name}Arm64Probe") {
        source.set(layout.projectDirectory.file("src/main/native/probe.S"))
        ndkRevision.set(androidComponents.sdkComponents.ndkDirectory.map { it.file("source.properties") })
    }
    checkNotNull(variant.sources.jniLibs).addGeneratedSourceDirectory(task, CompileProbe::nativeOutput)
    checkNotNull(variant.sources.assets).addGeneratedSourceDirectory(task, CompileProbe::assetOutput)
}

// Optional host integration test against the exact ELF and manifest from the debug APK.
providers.gradleProperty("probeQemu").orNull?.let { emulator ->
    tasks.withType<Test>().matching { it.name == "testDebugUnitTest" }.configureEach {
        dependsOn("assembleDebug")
        val apk = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk")
        inputs.file(apk)
        systemProperty("probe.apk", apk.get().asFile.absolutePath)
        systemProperty("probe.qemu", emulator)
    }
}

// The experimental Linux/glibc adapter exists only on the test classpath when requested.
providers.gradleProperty("box64Lab").orNull?.let { lab ->
    require(providers.gradleProperty("probeQemu").isPresent) { "Informe -PprobeQemu também." }
    android.sourceSets.getByName("test").java.srcDir("../experiments/box64/test")
    tasks.withType<Test>().matching { it.name == "testDebugUnitTest" }.configureEach {
        systemProperty("box64.lab", lab)
        inputs.files("$lab/usr/bin/box64", "$lab/probe-x86_64")
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250107")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

// Optional end-to-end test of the companion installed files under QEMU + AOSP Bionic.
providers.gradleProperty("box64Sysroot").orNull?.let { sysroot ->
    require(providers.gradleProperty("probeQemu").isPresent) { "Informe -PprobeQemu também." }
    tasks.withType<Test>().matching { it.name == "testDebugUnitTest" }.configureEach {
        dependsOn(if (offlineRuntime == null) ":box64:assembleDebug" else ":app:assembleDebug")
        val apk = if (offlineRuntime == null) rootProject.file("box64/build/outputs/apk/debug/box64-debug.apk")
            else layout.buildDirectory.file("outputs/apk/debug/app-debug.apk").get().asFile
        inputs.file(apk)
        inputs.dir(sysroot)
        systemProperty("box64.apk", apk.absolutePath)
        systemProperty("box64.sysroot", file(sysroot).absolutePath)
    }
}

if (providers.gradleProperty("wineLab").orNull == "true" && providers.gradleProperty("box64Sysroot").isPresent) {
    tasks.withType<Test>().matching { it.name == "testDebugUnitTest" }.configureEach {
        dependsOn(if (offlineRuntime == null) ":wine:assembleDebug" else ":app:assembleDebug")
        val apk = if (offlineRuntime == null) rootProject.file("wine/build/outputs/apk/debug/wine-debug.apk")
            else layout.buildDirectory.file("outputs/apk/debug/app-debug.apk").get().asFile
        inputs.file(apk)
        systemProperty("wine.apk", apk.absolutePath)
    }
}

// External fixture, never packaged. Test the same PE the user can import via SAF.
if (providers.gradleProperty("wineLab").orNull == "true" && providers.gradleProperty("box64Sysroot").isPresent) {
    val fixture = layout.buildDirectory.file("wine-test/EasyExe-child-x64.exe")
    val ndk = androidComponents.sdkComponents.ndkDirectory
    val buildChild by tasks.registering(Exec::class) {
        inputs.files("../experiments/wine/build-child.sh", "../experiments/wine/child.c", "../experiments/wine/kernel32.def")
        inputs.file(ndk.map { it.file("source.properties") })
        outputs.file(fixture)
        commandLine("bash", "../experiments/wine/build-child.sh", ndk.get().asFile, fixture.get().asFile)
    }
    tasks.withType<Test>().matching { it.name == "testDebugUnitTest" }.configureEach {
        dependsOn(buildChild)
        inputs.file(fixture)
        systemProperty("wine.child", fixture.get().asFile.absolutePath)
    }
}
