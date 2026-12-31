plugins { id("com.android.application") }

android {
    namespace = "dev.easyexe.wine"
    compileSdk = 35
    ndkVersion = "28.2.13676358"
    defaultConfig {
        applicationId = "dev.easyexe.wine"
        minSdk = 29
        targetSdk = 35
        versionCode = 3
        versionName = "10.0-3"
    }
    sourceSets.getByName("main") {
        res.srcDir("../box64/src/main/res")
        jniLibs.srcDir("build/payload/lib")
        assets.srcDir("build/payload/assets")
    }
    packaging.jniLibs {
        useLegacyPackaging = true
        keepDebugSymbols += "**/libwine_*.so"
    }
}

val wineNdk = androidComponents.sdkComponents.ndkDirectory
val prepareWine by tasks.registering(Exec::class) {
    inputs.files("prepare.sh", "../experiments/wine/ping.c", "../experiments/wine/kernel32.def")
    inputs.file(wineNdk.map { it.file("source.properties") })
    outputs.dirs("build/payload", "build/source", "build/host")
    commandLine("bash", "prepare.sh", wineNdk.get().asFile.absolutePath)
}
tasks.named("preBuild") { dependsOn(prepareWine) }
