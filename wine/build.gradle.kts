plugins { id("com.android.application") }

android {
    namespace = "dev.easyexe.wine"
    compileSdk = 35
    ndkVersion = "28.2.13676358"
    defaultConfig {
        applicationId = "dev.easyexe.wine"
        minSdk = 29
        targetSdk = 35
        versionCode = 2
        versionName = "10.0-2"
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

val prepareWine by tasks.registering(Exec::class) {
    inputs.file("prepare.sh")
    outputs.dirs("build/payload", "build/source", "build/host")
    commandLine("bash", "prepare.sh")
}
tasks.named("preBuild") { dependsOn(prepareWine) }
