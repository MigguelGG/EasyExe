plugins { id("com.android.application") }

android {
    namespace = "dev.easyexe.box64"
    compileSdk = 35
    ndkVersion = "28.2.13676358"
    defaultConfig {
        applicationId = "dev.easyexe.box64"
        minSdk = 29
        targetSdk = 35
        versionCode = 6
        versionName = "0.4.4-6"
    }
    packaging.jniLibs {
        useLegacyPackaging = true
        keepDebugSymbols += "**/libeasyexe_*.so"
    }
}

// PackageManager installs the host and guests. Only Box64 is passed to execve.
abstract class BuildBox64 : DefaultTask() {
    @get:InputFile abstract val script: RegularFileProperty
    @get:InputFile abstract val patch: RegularFileProperty
    @get:InputFile abstract val guest: RegularFileProperty
    @get:InputFile abstract val unixProbe: RegularFileProperty
    @get:InputFile abstract val sharedObject: RegularFileProperty
    @get:InputFile abstract val hostLibc: RegularFileProperty
    @get:InputFile abstract val ndkRevision: RegularFileProperty
    @get:OutputDirectory abstract val natives: DirectoryProperty
    @get:OutputDirectory abstract val metadata: DirectoryProperty
    @get:Inject abstract val commands: ExecOperations

    @TaskAction fun build() {
        commands.exec {
            commandLine("bash", script.get().asFile, ndkRevision.get().asFile.parentFile,
                patch.get().asFile, guest.get().asFile, natives.get().asFile,
                metadata.get().asFile, temporaryDir, unixProbe.get().asFile,
                sharedObject.get().asFile, hostLibc.get().asFile)
        }
    }
}

androidComponents.onVariants { variant ->
    val task = tasks.register<BuildBox64>("build${variant.name.replaceFirstChar { it.uppercase() }}Box64") {
        script.set(layout.projectDirectory.file("build-box64.sh"))
        patch.set(layout.projectDirectory.file("easyexe-dispatch.patch"))
        guest.set(rootProject.layout.projectDirectory.file("experiments/box64/probe-x86_64.S"))
        unixProbe.set(rootProject.layout.projectDirectory.file("experiments/box64/probe-unix.S"))
        sharedObject.set(rootProject.layout.projectDirectory.file("experiments/box64/libunix.c"))
        hostLibc.set(file("/lib/x86_64-linux-gnu/libc.so.6"))
        ndkRevision.set(androidComponents.sdkComponents.ndkDirectory.map { it.file("source.properties") })
    }
    checkNotNull(variant.sources.jniLibs).addGeneratedSourceDirectory(task, BuildBox64::natives)
    checkNotNull(variant.sources.assets).addGeneratedSourceDirectory(task, BuildBox64::metadata)
}
