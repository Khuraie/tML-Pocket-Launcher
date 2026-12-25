package app.com.tmlpocket.feature.launcher

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale
import kotlin.math.roundToLong
import org.json.JSONObject

/**
 * Computes non-overlapping, symlink-safe on-device storage totals for each launcher category.
 * All filesystem walks use NOFOLLOW_LINKS so symbolic links cannot cause loops or double-counting.
 */
internal data class StorageUsageBreakdown(
    val terrariaBytes: Long = 0L,
    val tmodloaderBytes: Long = 0L,
    val modsBytes: Long = 0L,
    val savesAndBackupsBytes: Long = 0L,
    val runtimesAndPluginsBytes: Long = 0L,
    val astcCacheBytes: Long = 0L,
    val shaderCacheBytes: Long = 0L,
    val downloadCacheBytes: Long = 0L,
    val instanceCount: Int = 0,
) {
    val totalBytes: Long
        get() = terrariaBytes +
            tmodloaderBytes +
            modsBytes +
            savesAndBackupsBytes +
            runtimesAndPluginsBytes +
            astcCacheBytes +
            shaderCacheBytes +
            downloadCacheBytes

    fun toJson(): JSONObject = JSONObject()
        .put("terrariaBytes", terrariaBytes)
        .put("tmodloaderBytes", tmodloaderBytes)
        .put("modsBytes", modsBytes)
        .put("savesAndBackupsBytes", savesAndBackupsBytes)
        .put("runtimesAndPluginsBytes", runtimesAndPluginsBytes)
        .put("astcCacheBytes", astcCacheBytes)
        .put("shaderCacheBytes", shaderCacheBytes)
        .put("downloadCacheBytes", downloadCacheBytes)
        .put("totalBytes", totalBytes)
        .put("instanceCount", instanceCount)

    companion object {
        internal val SHADER_CACHE_DIRS = listOf(
            "egl-blob-cache",
            "angle-blob-cache",
            "turnip-shader-cache",
            "dxvk-state-cache",
            "gl-program-cache",
            "dxbc-cache",
        )

        internal val ASTC_CACHE_DIRS = listOf(
            "astc-6x6-v1",
            "astc-6x6-legacy-v1",
        )

        internal val UPDATE_APK_CACHE_DIRS = listOf(
            "launcher-updates",
            "apk-updates",
        )

        private val RUNTIME_AND_PLUGIN_FILES_DIRS = listOf(
            "launcher",
            "renderers",
            "renderer-packages",
            "mod-development",
            "control-layout-packs",
        )

        private val MODS_AND_PACKS_DIRS = listOf(
            "Mods",
            "ResourcePacks",
            "ResourcePacks.inactive",
        )

        private val SAVE_DIRS = listOf(
            "Players",
            "Worlds",
            "ConfigBackups",
        )

        internal fun isVkPipelineCacheFile(name: String): Boolean =
            name.startsWith("vk_pipeline") &&
                (name.endsWith(".bin") || name.endsWith(".bin.tmp"))

        internal fun isDownloadCacheFile(name: String): Boolean =
            name.startsWith("package-") ||
                name.startsWith("tml-") ||
                name.startsWith("workshop-")

        internal fun isReleaseDownloadFile(name: String): Boolean =
            name.startsWith("tml-") || name.startsWith("release-")

        fun measure(
            filesDir: File,
            cacheDir: File,
            noBackupFilesDir: File,
            packageRoot: File,
            dataRoot: File,
        ): StorageUsageBreakdown {
            var terrariaBytes = treeBytes(File(noBackupFilesDir, "pe-textures"))
            var tmodloaderBytes = 0L

            val gamesDir = File(packageRoot, "games")
            forEachDirectChild(gamesDir) { child ->
                val name = child.fileName?.toString().orEmpty()
                when {
                    name == "terraria" || name.startsWith("terraria-") ->
                        terrariaBytes += treeBytes(child.toFile())
                    name == "tmodloader" || name.startsWith("tmodloader-") ->
                        tmodloaderBytes += treeBytes(child.toFile())
                }
            }

            val userDataDirs = instanceUserDataDirs(dataRoot)
            var modsBytes = 0L
            var savesAndBackupsBytes = treeBytes(File(dataRoot, "backups"))
            for (userData in userDataDirs) {
                for (dirName in MODS_AND_PACKS_DIRS) {
                    modsBytes += treeBytes(File(userData, dirName))
                }
                for (dirName in SAVE_DIRS) {
                    savesAndBackupsBytes += treeBytes(File(userData, dirName))
                }
            }

            var runtimesAndPluginsBytes = treeBytes(File(noBackupFilesDir, "vulkan-drivers"))
            for (dirName in RUNTIME_AND_PLUGIN_FILES_DIRS) {
                runtimesAndPluginsBytes += treeBytes(File(filesDir, dirName))
            }
            forEachDirectChild(filesDir) { child ->
                val name = child.fileName?.toString().orEmpty()
                if (name == "runtime" || name.startsWith("runtime-")) {
                    runtimesAndPluginsBytes += treeBytes(child.toFile())
                }
            }

            val astcCacheBytes = ASTC_CACHE_DIRS.sumOf { treeBytes(File(cacheDir, it)) }

            var shaderCacheBytes = SHADER_CACHE_DIRS.sumOf { treeBytes(File(cacheDir, it)) }
            var downloadCacheBytes = 0L
            forEachDirectChild(cacheDir) { child ->
                val name = child.fileName?.toString().orEmpty()
                if (isVkPipelineCacheFile(name)) {
                    shaderCacheBytes += regularFileBytes(child)
                } else if (isDownloadCacheFile(name)) {
                    downloadCacheBytes += regularFileBytes(child)
                }
            }
            forEachDirectChild(File(filesDir, "downloads")) { child ->
                val name = child.fileName?.toString().orEmpty()
                if (isReleaseDownloadFile(name)) {
                    downloadCacheBytes += regularFileBytes(child)
                }
            }
            for (dirName in UPDATE_APK_CACHE_DIRS) {
                forEachDirectChild(File(cacheDir, dirName)) { child ->
                    downloadCacheBytes += regularFileBytes(child)
                }
            }

            return StorageUsageBreakdown(
                terrariaBytes = terrariaBytes,
                tmodloaderBytes = tmodloaderBytes,
                modsBytes = modsBytes,
                savesAndBackupsBytes = savesAndBackupsBytes,
                runtimesAndPluginsBytes = runtimesAndPluginsBytes,
                astcCacheBytes = astcCacheBytes,
                shaderCacheBytes = shaderCacheBytes,
                downloadCacheBytes = downloadCacheBytes,
                instanceCount = userDataDirs.size,
            )
        }

        fun fromJson(json: JSONObject?): StorageUsageBreakdown? {
            if (json == null) return null
            return StorageUsageBreakdown(
                terrariaBytes = json.optLong("terrariaBytes", 0L).coerceAtLeast(0L),
                tmodloaderBytes = json.optLong("tmodloaderBytes", 0L).coerceAtLeast(0L),
                modsBytes = json.optLong("modsBytes", 0L).coerceAtLeast(0L),
                savesAndBackupsBytes = json.optLong("savesAndBackupsBytes", 0L).coerceAtLeast(0L),
                runtimesAndPluginsBytes = json.optLong("runtimesAndPluginsBytes", 0L).coerceAtLeast(0L),
                astcCacheBytes = json.optLong("astcCacheBytes", 0L).coerceAtLeast(0L),
                shaderCacheBytes = json.optLong("shaderCacheBytes", 0L).coerceAtLeast(0L),
                downloadCacheBytes = json.optLong("downloadCacheBytes", 0L).coerceAtLeast(0L),
                instanceCount = json.optInt("instanceCount", 0).coerceAtLeast(0),
            )
        }

        fun formatBytes(bytes: Long): String = when {
            bytes < 0L -> "—"
            bytes < 1024L -> "$bytes B"
            bytes < 1_048_576L -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
            bytes < 1_073_741_824L -> String.format(Locale.ROOT, "%.1f MB", bytes / 1_048_576.0)
            else -> String.format(Locale.ROOT, "%.2f GB", bytes / 1_073_741_824.0)
        }

        fun formatSizeWithShare(bytes: Long, totalBytes: Long): String {
            val safeBytes = bytes.coerceAtLeast(0L)
            val size = formatBytes(safeBytes)
            if (safeBytes == 0L || totalBytes <= 0L) return size
            val ratio = safeBytes.toDouble() * 100.0 / totalBytes.toDouble()
            val share = if (ratio < 1.0) {
                "<1%"
            } else {
                "${ratio.roundToLong().coerceIn(1L, 100L)}%"
            }
            return "$size · $share"
        }

        internal fun treeBytes(root: File): Long {
            val rootPath = root.toPath()
            val rootAttrs = readAttributesNoFollow(rootPath) ?: return 0L
            if (rootAttrs.isSymbolicLink) return 0L
            if (rootAttrs.isRegularFile) return rootAttrs.size().coerceAtLeast(0L)
            if (!rootAttrs.isDirectory) return 0L

            var total = 0L
            val stack = ArrayDeque<Path>()
            stack.addLast(rootPath)
            while (stack.isNotEmpty()) {
                val current = stack.removeLast()
                runCatching {
                    Files.newDirectoryStream(current).use { stream ->
                        for (child in stream) {
                            val attrs = readAttributesNoFollow(child) ?: continue
                            when {
                                attrs.isSymbolicLink -> continue
                                attrs.isRegularFile -> total += attrs.size().coerceAtLeast(0L)
                                attrs.isDirectory -> stack.addLast(child)
                            }
                        }
                    }
                }
            }
            return total
        }

        internal fun regularFileBytes(file: File): Long = regularFileBytes(file.toPath())

        private fun regularFileBytes(path: Path): Long {
            val attrs = readAttributesNoFollow(path) ?: return 0L
            return if (!attrs.isSymbolicLink && attrs.isRegularFile) {
                attrs.size().coerceAtLeast(0L)
            } else {
                0L
            }
        }

        private fun instanceUserDataDirs(dataRoot: File): List<File> {
            val result = mutableListOf<File>()
            val defaultUserData = File(dataRoot, "userdata")
            if (isRealDirectory(defaultUserData.toPath())) result.add(defaultUserData)

            val instancesDir = File(dataRoot, "instances")
            forEachDirectChild(instancesDir) { entry ->
                val attrs = readAttributesNoFollow(entry) ?: return@forEachDirectChild
                if (attrs.isSymbolicLink || !attrs.isDirectory) return@forEachDirectChild
                val userData = entry.resolve("userdata")
                if (isRealDirectory(userData)) result.add(userData.toFile())
            }
            return result
        }

        private fun forEachDirectChild(directory: File, action: (Path) -> Unit) {
            val dirPath = directory.toPath()
            if (!isRealDirectory(dirPath)) return
            runCatching {
                Files.newDirectoryStream(dirPath).use { stream ->
                    for (child in stream) action(child)
                }
            }
        }

        private fun isRealDirectory(path: Path): Boolean {
            val attrs = readAttributesNoFollow(path) ?: return false
            return !attrs.isSymbolicLink && attrs.isDirectory
        }

        private fun readAttributesNoFollow(path: Path): BasicFileAttributes? = runCatching {
            Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        }.getOrNull()
    }
}
