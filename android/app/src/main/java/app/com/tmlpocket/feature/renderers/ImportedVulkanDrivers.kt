package app.com.tmlpocket.feature.renderers

import android.content.Context
import android.os.Build
import java.io.DataInputStream
import java.io.File
import java.io.InterruptedIOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipFile
import org.json.JSONObject

internal class ImportedVulkanDrivers(context: Context) {
    private val root = File(context.noBackupFilesDir, "vulkan-drivers")

    data class Driver(val id: String, val name: String, val library: File)

    companion object {
        const val MAX_BYTES = 256L * 1024 * 1024
        private val idPattern = Regex("custom-[0-9a-f]{64}")
        internal val libraryPattern = Regex("[A-Za-z0-9_][A-Za-z0-9_.+@-]{0,159}\\.so(?:\\.[0-9]+)*")
    }

    fun find(id: String): Driver? {
        if (!idPattern.matches(id)) return null
        val directory = File(root, id)
        return runCatching {
            val meta = JSONObject(File(directory, "meta.json").readText())
            val libraryName = meta.getString("libraryName")
            require(libraryPattern.matches(libraryName))
            val library = File(directory, libraryName)
            check(library.isFile)
            val name = listOf(meta.getString("name"), meta.optString("driverVersion")).filter { it.isNotBlank() }.joinToString(" · ")
            Driver(id, name, library)
        }.getOrNull()
    }

    fun list(): List<Driver> = root.list().orEmpty().mapNotNull(::find).sortedBy { it.name }

    fun delete(id: String): Boolean {
        if (!idPattern.matches(id)) return false
        val directory = File(root, id)
        return directory.isDirectory && directory.deleteRecursively()
    }

    fun install(archive: File, cancelled: () -> Boolean): Driver {
        require(archive.length() in 1..MAX_BYTES) { "驱动包过大或为空" }
        val hash = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        archive.inputStream().use { input ->
            while (true) {
                if (cancelled()) throw InterruptedIOException("已取消")
                val count = input.read(buffer)
                if (count < 0) break
                hash.update(buffer, 0, count)
            }
        }
        val id = "custom-" + hash.digest().joinToString("") { "%02x".format(it) }
        find(id)?.let { return it }
        check(root.isDirectory || root.mkdirs())
        val stage = Files.createTempDirectory(root.toPath(), ".import-").toFile()
        try {
            ZipFile(archive).use { zip ->
                require(zip.size() in 2..512) { "无效的 Vulkan 驱动包" }
                var remaining = MAX_BYTES
                for (entry in zip.entries()) {
                    val name = entry.name
                    if (name != "meta.json" && !libraryPattern.matches(name)) continue
                    val limit = if (name == "meta.json") minOf(remaining, 64 * 1024L) else remaining
                    require(entry.size in 1..limit) { "无效的 Vulkan 驱动包" }
                    val dest = File(stage, name)
                    require(dest.createNewFile()) { "无效的 Vulkan 驱动包" }
                    var copied = 0L
                    val crc = CRC32()
                    zip.getInputStream(entry).use { input ->
                        dest.outputStream().use { output ->
                            while (true) {
                                if (cancelled()) throw InterruptedIOException("已取消")
                                val count = input.read(buffer)
                                if (count < 0) break
                                copied += count
                                require(copied <= entry.size) { "无效的 Vulkan 驱动包" }
                                crc.update(buffer, 0, count)
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                    require(copied == entry.size && crc.value == entry.crc) { "无效的 Vulkan 驱动包" }
                    if (name != "meta.json") {
                        val header = ByteArray(20)
                        require(copied >= 64) { "驱动必须是 ARM64 共享库" }
                        DataInputStream(dest.inputStream()).use { it.readFully(header) }
                        require(header.copyOfRange(0, 6).contentEquals(byteArrayOf(127, 69, 76, 70, 2, 1)) &&
                            header[16] == 3.toByte() && header[17] == 0.toByte() &&
                            header[18] == 183.toByte() && header[19] == 0.toByte()) { "驱动必须是 ARM64 共享库" }
                    }
                    check(dest.setReadOnly())
                    remaining -= copied
                }
            }
            val metaFile = File(stage, "meta.json")
            require(metaFile.isFile) { "驱动 ZIP 根目录需要 meta.json" }
            val meta = JSONObject(metaFile.readText())
            require(meta.optInt("schemaVersion", 1) == 1 && meta.optString("name").isNotBlank()) { "无效的 Vulkan 驱动包" }
            require(meta.optInt("minApi", 0) <= Build.VERSION.SDK_INT) { "驱动需要更高的 Android 版本" }
            val library = meta.optString("libraryName")
            require(libraryPattern.matches(library) && File(stage, library).isFile) { "找不到驱动清单指定的入口库" }
            if (cancelled()) throw InterruptedIOException("已取消")
            val installed = File(root, id)
            if (installed.exists() && find(id) == null) installed.deleteRecursively()
            check(stage.renameTo(installed) || find(id) != null) { "无法保存驱动包" }
            return checkNotNull(find(id))
        } finally {
            if (stage.exists()) stage.deleteRecursively()
        }
    }
}
