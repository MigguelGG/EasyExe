package dev.easyexe.service.runtime

import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.util.Properties

internal fun androidRuntime(context: Context): RuntimeManager {
    val app = context.applicationContext
    val device = Device(Build.SUPPORTED_ABIS.toList(), Process.is64Bit())
    val catalog = NativeCatalog(app.applicationInfo.nativeLibraryDir?.let(::File), device) {
        val manifest = Properties()
        app.assets.open("easyexe-probe.properties").use { manifest.load(it) }
        mapOf(Component.PROBE to NativeSpec(
            manifest.getProperty("version", ""), manifest.getProperty("sha256", ""),
        ))
    }
    val storage = RuntimeStorage(
        File(app.noBackupFilesDir, "runtime-components"),
        File(app.cacheDir, "runtime"),
    )
    return RuntimeManager(device, catalog, storage,
        discoverWine = {
            val info = app.companionInfo(WinePackage.ID, "Wine Lab")
            WinePackage(File(checkNotNull(info.nativeLibraryDir)), File(info.sourceDir))
        },
    ) { app.installedBox64() }
}

/** Signature check precedes reading the companion. No class loader or package code is imported. */
@Suppress("DEPRECATION")
private fun Context.companionInfo(id: String, name: String): android.content.pm.ApplicationInfo {
    check(Build.VERSION.SDK_INT >= 29) { "Requer Android 10 ou superior." }
    check(File("/system/bin/linker64").canExecute()) { "Carregador Android ARM64 indisponível." }
    if (dev.easyexe.BuildConfig.OFFLINE_RUNTIME) return applicationInfo
    val manager = packageManager
    val info = try {
        manager.getApplicationInfo(id, 0)
    } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
        error("Módulo ausente. Instale EasyExe $name da mesma compilação.")
    }
    check(info.enabled) { "Módulo desativado no Android." }
    check(manager.checkSignatures(packageName, info.packageName) ==
        android.content.pm.PackageManager.SIGNATURE_MATCH) {
        "Assinatura incompatível. Use APKs da mesma compilação."
    }
    return info
}

private fun Context.installedBox64(): Box64Package {
    val info = companionInfo(Box64Package.ID, "Box64")
    val directory = checkNotNull(info.nativeLibraryDir) { "Diretório nativo ausente." }
    val properties = Properties()
    java.util.zip.ZipFile(info.sourceDir).use { apk ->
        val entry = checkNotNull(apk.getEntry("assets/box64.properties")) { "Manifesto Box64 ausente." }
        check(entry.size in 1L..1024L) { "Manifesto Box64 inválido." }
        apk.getInputStream(entry).use { properties.load(it) }
    }
    return Box64Package(File(directory), properties)
}
