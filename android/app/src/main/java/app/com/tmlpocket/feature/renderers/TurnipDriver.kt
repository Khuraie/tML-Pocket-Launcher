package app.com.tmlpocket.feature.renderers

import android.content.Context
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20
import android.os.Build
import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.FutureTask
import java.util.zip.ZipFile

object TurnipDriver {
    private const val TAG = "tMLPocketTurnip"
    private const val DRIVER_TAG = "turnip-51359de9"
    private const val BUNDLED_SONAME = "libvulkan_freedreno.so"
    const val CUSTOM_PREFIX = "custom:"
    private const val MAX_META_BYTES = 64 * 1024
    private const val MAX_SO_BYTES = 64L * 1024 * 1024
    private val VALID_ID = Regex("[a-zA-Z0-9_-]{1,64}")
    private val VALID_SONAME = Regex("[a-zA-Z0-9._-]+\\.so")

    @Volatile private var libraryLoaded = false
    @Volatile private var turboRequested = false
    @Volatile private var activePendingMarker: File? = null

    // The custom loader is currently enabled on 4 KiB page-size devices.
    val compatible: Boolean by lazy {
        Process.is64Bit() && Build.SUPPORTED_64_BIT_ABIS.firstOrNull() == "arm64-v8a" &&
            Os.sysconf(OsConstants._SC_PAGESIZE) == 4096L && runCatching {
                // Leave SDL's render thread and Compose's EGL context untouched.
                val probe = FutureTask { isAdreno() }
                Thread(probe, "Turnip GPU check").start()
                probe.get()
            }.getOrDefault(false)
    }

    private fun isAdreno(): Boolean {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, version, 0, version, 1)) return false
        var surface = EGL14.EGL_NO_SURFACE
        var context = EGL14.EGL_NO_CONTEXT
        try {
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            val filter = intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE)
            if (!EGL14.eglChooseConfig(display, filter, 0, configs, 0, 1, count, 0) || count[0] == 0) return false
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            if (context == EGL14.EGL_NO_CONTEXT) return false
            surface = EGL14.eglCreatePbufferSurface(display, configs[0],
                intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            if (surface == EGL14.EGL_NO_SURFACE || !EGL14.eglMakeCurrent(display, surface, surface, context)) return false
            return GLES20.glGetString(GLES20.GL_RENDERER)?.contains("Adreno", ignoreCase = true) == true
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            // Never call eglTerminate on EGL_DEFAULT_DISPLAY: it is shared process-wide with HWUI/Compose.
            EGL14.eglReleaseThread()
        }
    }

    private external fun prepare(
        nativeDir: String,
        driverDir: String,
        libraryName: String,
        requireTurnipName: Boolean,
    ): Boolean

    private external fun setTurbo(enabled: Boolean): Boolean

    private fun customRoot(context: Context): File = File(context.codeCacheDir, "turnip-custom")

    fun isValidSetting(value: String): Boolean =
        value == "system" || value == "turnip" ||
            (value.startsWith(CUSTOM_PREFIX) && VALID_ID.matches(value.removePrefix(CUSTOM_PREFIX)))

    private fun pendingMarker(context: Context, selection: String = "turnip"): File {
        val dir = if (selection.startsWith(CUSTOM_PREFIX)) {
            val id = selection.removePrefix(CUSTOM_PREFIX)
            if (VALID_ID.matches(id)) File(customRoot(context), id) else File(context.codeCacheDir, DRIVER_TAG)
        } else {
            File(context.codeCacheDir, DRIVER_TAG)
        }
        return File(dir, ".launch-pending")
    }

    fun markFirstFrame(context: Context) {
        runCatching { activePendingMarker?.delete() }
        activePendingMarker = null
        runCatching { pendingMarker(context, "turnip").delete() }
    }

    fun clearCrashFallback(context: Context, selection: String = "turnip") {
        if (selection == "system") return
        runCatching { pendingMarker(context, selection).delete() }
    }

    fun setGpuTurbo(enabled: Boolean) {
        turboRequested = enabled
        if (libraryLoaded) runCatching { setTurbo(enabled) }
    }

    fun onActivityPaused() {
        if (libraryLoaded && turboRequested) runCatching { setTurbo(false) }
    }

    fun onActivityResumed() {
        if (libraryLoaded && turboRequested) runCatching { setTurbo(true) }
    }

    fun onActivityDestroyed() {
        val wasActive = libraryLoaded && turboRequested
        turboRequested = false
        if (wasActive) runCatching { setTurbo(false) }
    }

    fun listCustomDrivers(context: Context): JSONArray {
        val result = JSONArray()
        val dirs = customRoot(context).listFiles()?.filter { it.isDirectory && VALID_ID.matches(it.name) }
            ?.sortedByDescending { it.lastModified() }.orEmpty()
        for (dir in dirs) {
            val metaFile = File(dir, "meta.json")
            if (!metaFile.isFile) continue
            val meta = runCatching { JSONObject(metaFile.readText()) }.getOrNull() ?: continue
            val libraryName = meta.optString("libraryName").trim()
            if (!VALID_SONAME.matches(libraryName) || !File(dir, libraryName).isFile) continue
            val id = dir.name
            result.put(
                JSONObject()
                    .put("id", id)
                    .put("key", "$CUSTOM_PREFIX$id")
                    .put("name", meta.optString("name").ifBlank { libraryName.removeSuffix(".so") })
                    .put("version", meta.optString("version"))
                    .put("author", meta.optString("author"))
                    .put("libraryName", libraryName),
            )
        }
        return result
    }

    fun importDriver(context: Context, zipFile: File): JSONObject {
        ZipFile(zipFile).use { zip ->
            val entries = zip.entries().asSequence().filter { !it.isDirectory }.toList()
            val metaEntry = entries.firstOrNull { entry ->
                val normalized = entry.name.replace('\\', '/').trimStart('/')
                !normalized.contains("..") && (normalized == "meta.json" || normalized.endsWith("/meta.json"))
            } ?: error("无效的 AdrenoTools 驱动包：缺少 meta.json")

            val metaBytes = zip.getInputStream(metaEntry).use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    require(total <= MAX_META_BYTES) { "驱动 meta.json 过大" }
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
            val meta = JSONObject(String(metaBytes, Charsets.UTF_8))
            val libraryName = meta.optString("libraryName").trim()
            require(VALID_SONAME.matches(libraryName)) { "无效的驱动库文件名：$libraryName" }

            val metaPrefix = metaEntry.name.replace('\\', '/').trimStart('/').substringBeforeLast('/', "")
            val expectedPath = if (metaPrefix.isEmpty()) libraryName else "$metaPrefix/$libraryName"
            val soEntry = entries.firstOrNull {
                val n = it.name.replace('\\', '/').trimStart('/')
                !n.contains("..") && (n == expectedPath || n == libraryName)
            } ?: error("驱动包中缺少 $libraryName")

            val root = customRoot(context)
            check(root.isDirectory || root.mkdirs())
            val tmp = File.createTempFile("turnip-import-", ".so", root)
            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L
            val header = ByteArray(20)
            var headerRead = 0
            try {
                zip.getInputStream(soEntry).use { input ->
                    tmp.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            totalBytes += n
                            require(totalBytes <= MAX_SO_BYTES) { "驱动库文件超过 64 MiB 上限" }
                            if (headerRead < header.size) {
                                val take = minOf(n, header.size - headerRead)
                                System.arraycopy(buf, 0, header, headerRead, take)
                                headerRead += take
                            }
                            digest.update(buf, 0, n)
                            output.write(buf, 0, n)
                        }
                    }
                }
                val isArm64Elf = headerRead == header.size &&
                    header[0] == 0x7f.toByte() && header[1] == 'E'.code.toByte() &&
                    header[2] == 'L'.code.toByte() && header[3] == 'F'.code.toByte() &&
                    header[4] == 2.toByte() && header[5] == 1.toByte() &&
                    ((header[18].toInt() and 0xff) or ((header[19].toInt() and 0xff) shl 8)) == 183
                require(isArm64Elf) { "驱动库不是有效的 ARM64 (aarch64) ELF 文件" }

                val hash = digest.digest().take(6).joinToString("") { "%02x".format(it) }
                val id = "drv-$hash"
                val targetDir = File(root, id)
                check(targetDir.isDirectory || targetDir.mkdirs())
                val targetSo = File(targetDir, libraryName)
                if (targetSo.exists()) targetSo.delete()
                if (!tmp.setReadOnly() || !tmp.renameTo(targetSo)) {
                    throw IOException("无法保存自定义驱动库")
                }
                val cleanName = meta.optString("name").trim().ifBlank { libraryName.removeSuffix(".so") }.take(80)
                val cleanVersion = meta.optString("driverVersion").trim().take(40)
                val cleanAuthor = meta.optString("author").trim().take(40)
                val savedMeta = JSONObject()
                    .put("id", id)
                    .put("key", "$CUSTOM_PREFIX$id")
                    .put("name", cleanName)
                    .put("version", cleanVersion)
                    .put("author", cleanAuthor)
                    .put("libraryName", libraryName)
                File(targetDir, "meta.json").writeText(savedMeta.toString(2))
                File(targetDir, ".launch-pending").delete()
                return savedMeta
            } finally {
                tmp.delete()
            }
        }
    }

    fun deleteCustomDriver(context: Context, keyOrId: String): Boolean {
        val id = keyOrId.removePrefix(CUSTOM_PREFIX)
        if (!VALID_ID.matches(id)) return false
        val dir = File(customRoot(context), id)
        return dir.isDirectory && dir.deleteRecursively()
    }

    private fun pendingToken(): String = "${Build.FINGERPRINT}:vk11"

    fun enable(context: Context, selection: String = "turnip"): Boolean {
        if (!compatible || selection == "system") return false
        val isCustom = selection.startsWith(CUSTOM_PREFIX)
        val dir: File
        val libraryName: String
        val requireTurnipName: Boolean
        if (isCustom) {
            val id = selection.removePrefix(CUSTOM_PREFIX)
            if (!VALID_ID.matches(id)) return false
            dir = File(customRoot(context), id)
            val meta = runCatching { JSONObject(File(dir, "meta.json").readText()) }.getOrNull() ?: return false
            libraryName = meta.optString("libraryName").trim()
            if (!VALID_SONAME.matches(libraryName) || !File(dir, libraryName).isFile) return false
            requireTurnipName = false
        } else {
            dir = File(context.codeCacheDir, DRIVER_TAG)
            libraryName = BUNDLED_SONAME
            requireTurnipName = true
        }
        val pending = pendingMarker(context, selection)
        val token = pendingToken()
        if (pending.isFile && runCatching { pending.readText().trim() == token }.getOrDefault(false)) {
            Log.w(TAG, "Vulkan driver '$selection' crashed before first frame on previous launch; falling back to system Vulkan")
            return false
        }
        val driver = File(dir, libraryName)
        return try {
            if (!isCustom && !driver.isFile) {
                check(dir.isDirectory || dir.mkdirs())
                val tmp = File.createTempFile("driver", ".tmp", dir)
                try {
                    context.assets.open("turnip/" + driver.name).use { input ->
                        tmp.outputStream().use { output -> input.copyTo(output) }
                    }
                    if (!tmp.setReadOnly() || !tmp.renameTo(driver)) throw IOException("Cannot stage Turnip")
                } finally { tmp.delete() }
            }
            // Turnip reads Mesa options during the Vulkan probe. Preserve explicit overrides.
            Os.setenv("MESA_SHADER_CACHE_DISABLE", "false", false)
            Os.setenv("MESA_DISK_CACHE_DATABASE", "1", false)
            Os.setenv("MESA_SHADER_CACHE_DIR", context.cacheDir.absolutePath, false)
            System.loadLibrary("tml_turnip")
            libraryLoaded = true
            val ok = prepare(
                context.applicationInfo.nativeLibraryDir + "/",
                dir.absolutePath + "/",
                libraryName,
                requireTurnipName,
            )
            if (ok) {
                activePendingMarker = pending
                runCatching { pending.writeText(token) }
            }
            ok
        } catch (failure: LinkageError) {
            Log.w(TAG, "Turnip loader unavailable", failure)
            false
        } catch (failure: Exception) {
            Log.w(TAG, "Turnip driver unavailable", failure)
            false
        }
    }
}
