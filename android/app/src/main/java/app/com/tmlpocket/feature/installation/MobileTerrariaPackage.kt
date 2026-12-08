package app.com.tmlpocket.feature.installation

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import app.com.tmlpocket.R
import java.io.DataInputStream
import java.io.File
import java.util.zip.ZipFile
import org.json.JSONObject
import org.json.JSONArray

internal object MobileTerrariaPackage {
    const val DATA = "assets/bin/Data/"
    const val TARGET_TML = "2026.09.3.1"
    val shaders = listOf("PixelShader.xnb", "ScreenShader.xnb", "TileShader.xnb")
    const val CONTROL_ART_DIRECTORY = "mobile-controls"
    const val CONTROL_ART_REVISION = "1"

    fun convertedControlArt(terrariaRoot: File): File? {
        val art = File(terrariaRoot, CONTROL_ART_DIRECTORY)
        val revision = File(art, "revision")
        return art.takeIf { revision.isFile && revision.readText() == CONTROL_ART_REVISION }
    }

    fun requireLaunchArt(context: Context, game: InstalledGame, installer: GamePackageInstaller): File? {
        if (game.terrariaSource != TerrariaSource.ANDROID) return null
        val info = requireInstalled(context, installer.mobileTerrariaPackageName())
        check(inspectArchives(archives(info))) { context.getString(R.string.mobile_art_unsupported) }
        return checkNotNull(completeControlArt(context, game.terrariaRoot)) {
            context.getString(R.string.mobile_art_unavailable)
        }
    }

    fun completeControlArt(context: Context, terrariaRoot: File): File? =
        convertedControlArt(terrariaRoot)?.takeIf { hasControlSprites(context, it) }

    internal fun hasControlSprites(context: Context, root: File): Boolean {
        if (!root.isDirectory) return false
        val recipes = context.assets.open("mobile-controls/control-sprites.json").bufferedReader().use {
            JSONObject(it.readText()).getJSONObject("assets")
        }
        // New optional controls can use TouchDrawings until the next PE asset conversion.
        return recipes.keys().asSequence().all { name ->
            File(root, "$name.rawimg").length() > 12 || recipes.getJSONObject(name).optBoolean("optional")
        }
    }

    fun interface Progress {
        fun update(stage: String, current: Int, total: Int): Boolean
    }

    fun inspect(context: Context): JSONObject {
        val packages = MobileTerrariaChannel.entries.mapNotNull { channel ->
            val info = readInstalled(context, channel.packageName) ?: return@mapNotNull null
            val archives = archives(info)
            val supported = runCatching { inspectArchives(archives) }.getOrDefault(false)
            JSONObject()
                .put("status", if (supported) "unity" else "unsupported")
                .put("packageName", info.packageName)
                .put("channel", channel.id)
                .put("version", info.versionName.orEmpty())
                .put("apkCount", archives.size)
        }
        val selected = packages.firstOrNull { it.optString("status") == "unity" }
            ?: packages.firstOrNull()
        return (selected?.let { JSONObject(it.toString()) }
            ?: JSONObject().put("status", "not-installed"))
            .put("packages", JSONArray(packages))
    }

    // Refresh installed content on the next explicit conversion after changing output rules.
    private const val CONVERTER_REVISION = 11

    fun fingerprint(info: PackageInfo): String =
        "${info.packageName}:${info.longVersionCode}:${info.lastUpdateTime}:$CONVERTER_REVISION"

    fun installed(context: Context, packageName: String? = null): PackageInfo? {
        val channels = MobileTerrariaChannel.entries.filter { packageName == null || it.packageName == packageName }
        val candidates = channels.mapNotNull { channel ->
            readInstalled(context, channel.packageName)
        }
        return candidates.firstOrNull { runCatching { inspectArchives(archives(it)) }.getOrDefault(false) }
            ?: candidates.firstOrNull()
    }

    class NotInstalled : IllegalStateException("本机未检测到 Google Play 版 Terraria PE。")

    fun requireInstalled(context: Context, packageName: String? = null): PackageInfo {
        val name = packageName ?: MobileTerrariaChannel.GOOGLE_PLAY.packageName
        require(MobileTerrariaChannel.entries.any { it.packageName == name }) {
            "仅支持 Google Play 版 Terraria PE，请重新检测并转换资源"
        }
        return readInstalled(context, name) ?: throw NotInstalled()
    }

    @Suppress("DEPRECATION")
    private fun readInstalled(context: Context, packageName: String): PackageInfo? = try {
        context.packageManager.getPackageInfo(packageName, 0)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    fun archives(info: PackageInfo): List<File> {
        val application = checkNotNull(info.applicationInfo)
        return (listOf(application.sourceDir) + application.splitSourceDirs.orEmpty()).map(::File)
    }

    internal fun inspectArchives(archives: List<File>): Boolean {
        var bundle = false
        var streams = false
        for (file in archives) {
            ZipFile(file).use { zip ->
                val entry = zip.getEntry(DATA + "data.unity3d")
                if (!bundle && entry != null && !entry.isDirectory && entry.size >= 8) {
                    val signature = ByteArray(8)
                    DataInputStream(zip.getInputStream(entry)).use { it.readFully(signature) }
                    bundle = signature.contentEquals("UnityFS\u0000".toByteArray(Charsets.US_ASCII))
                }
                streams = streams || (zip.getEntry(DATA + "resources.resource")?.size ?: 0) > 0
            }
        }
        return bundle && streams
    }
}
