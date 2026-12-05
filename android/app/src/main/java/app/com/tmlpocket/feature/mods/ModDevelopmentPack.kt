package app.com.tmlpocket.feature.mods

import app.com.tmlpocket.feature.releases.TmlRelease
import app.com.tmlpocket.feature.releases.TmlReleaseClient
import java.io.File
import java.io.InterruptedIOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.zip.ZipFile

/** Framework metadata used only by tML's in-process Roslyn compiler. */
internal class ModDevelopmentPack(files: File) {
    private val root = File(files, "mod-development")
    val references = File(root, "net10.0-10.0.0")
    val installed get() = references.isDirectory

    fun install(cache: File, cancelled: () -> Boolean, progress: (String, Int) -> Unit): Unit = synchronized(installLock) {
        if (installed) return
        check(root.isDirectory || root.mkdirs()) { "无法创建模组开发环境目录" }
        val archive = TmlReleaseClient().download(pack, File(cache, "mod-development"), cancelled) { done, total ->
            progress("正在下载模组开发环境", (done * 100 / total).toInt())
        }
        // The launcher and editor share this staging directory.
        val staging = File(root, "extracting")
        try {
            staging.deleteRecursively()
            check(staging.mkdir()) { "无法解压模组开发环境" }
            ZipFile(archive).use { zip ->
                for (entry in zip.entries()) {
                    if (cancelled()) throw InterruptedIOException("操作已取消")
                    if (!entry.name.matches(referenceEntry)) continue
                    val target = File(staging, entry.name.substringAfterLast('/'))
                    zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
                }
            }
            check(staging.list()?.size == 167) { "模组开发环境引用程序集不完整" }
            if (cancelled()) throw InterruptedIOException("操作已取消")
            Files.move(staging.toPath(), references.toPath(), ATOMIC_MOVE)
        } finally {
            staging.deleteRecursively()
            archive.delete()
        }
    }

    private companion object {
        val installLock = Any()
        val referenceEntry = Regex("""ref/net10\.0/[A-Za-z0-9.]+\.dll""")
        val pack = TmlRelease(1, "10.0.0", "Microsoft.NETCore.App.Ref", false,
            "https://api.nuget.org/v3-flatcontainer/microsoft.netcore.app.ref/10.0.0/microsoft.netcore.app.ref.10.0.0.nupkg",
            7266017, "sha256:8f2b6f7741a571640ba2598dddb9c15ca8a3a0020240d024f2ce1ed264fa0a9b")
    }
}
