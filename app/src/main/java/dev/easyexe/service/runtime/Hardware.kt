package dev.easyexe.service.runtime

import android.app.ActivityManager
import android.content.Context
import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build

internal data class Hardware(
    val model: String,
    val android: String,
    val cpu: String,
    val gpu: String,
    val ramMiB: Long?,
) {
    companion object {
        private const val unavailable = "indisponível"
        private const val maxLength = 80
        private val separators = Regex("""[^\p{L}\p{N}.,_+()\-]+""")

        private fun technical(value: String?): String? = value?.take(maxLength)
            ?.replace(separators, " ")?.trim()
            ?.takeUnless { it.isEmpty() || it.equals(Build.UNKNOWN, ignoreCase = true) }

        /** Called on an IO worker only when the user requests diagnostics. */
        fun read(context: Context): Hardware {
            val api = " (API ${Build.VERSION.SDK_INT})"
            val release = technical(Build.VERSION.RELEASE) ?: unavailable
            val soc = if (Build.VERSION.SDK_INT >= 31) technical(Build.SOC_MODEL) else null
            val cpu = soc?.let { "SoC $it" }
                ?: technical(Build.HARDWARE)?.let { "plataforma $it" }
                ?: unavailable
            return Hardware(
                model = technical(Build.MODEL) ?: unavailable,
                android = release.take(maxLength - api.length) + api,
                cpu = cpu.take(maxLength),
                gpu = technical(runCatching { renderer() }.getOrNull()) ?: unavailable,
                ramMiB = runCatching {
                    val manager = context.getSystemService(ActivityManager::class.java)
                        ?: return@runCatching null
                    val info = ActivityManager.MemoryInfo()
                    manager.getMemoryInfo(info)
                    (info.totalMem / (1024L * 1024)).takeIf { it > 0 }
                }.getOrNull(),
            )
        }

        private fun renderer(): String? {
            // Never replace a context that belongs to another user of this worker.
            if (eglGetCurrentContext() != EGL_NO_CONTEXT) return null
            val display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
            if (display == EGL_NO_DISPLAY) return null
            if (!eglInitialize(display, IntArray(1), 0, IntArray(1), 0)) return null
            var context = EGL_NO_CONTEXT
            var surface = EGL_NO_SURFACE
            try {
                val attributes = intArrayOf(
                    EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
                    EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_NONE,
                )
                val configs = arrayOfNulls<EGLConfig>(1)
                val count = IntArray(1)
                if (!eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0)) return null
                val config = configs[0] ?: return null
                context = eglCreateContext(
                    display, config, EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE), 0,
                )
                if (context == EGL_NO_CONTEXT) return null
                surface = eglCreatePbufferSurface(
                    display, config, intArrayOf(EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE), 0,
                )
                if (surface == EGL_NO_SURFACE) return null
                if (!eglMakeCurrent(display, surface, surface, context)) return null
                return GLES20.glGetString(GLES20.GL_RENDERER)
            } finally {
                eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
                if (surface != EGL_NO_SURFACE) eglDestroySurface(display, surface)
                if (context != EGL_NO_CONTEXT) eglDestroyContext(display, context)
                eglTerminate(display)
                eglReleaseThread()
            }
        }
    }
}
