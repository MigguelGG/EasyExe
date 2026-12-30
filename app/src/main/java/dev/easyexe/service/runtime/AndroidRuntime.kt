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
    return RuntimeManager(device, catalog, storage)
}
