package app.com.tmlpocket.core.runtime

import android.content.Context
import android.system.Os
import android.system.OsConstants
import app.com.tmlpocket.feature.installation.GamePackageInstaller
import app.com.tmlpocket.feature.installation.MobileTerrariaPackage
import app.com.tmlpocket.feature.installation.MobileTerrariaConverter
import app.com.tmlpocket.feature.installation.GameStorage
import app.com.tmlpocket.feature.mods.LegacyTouchMod
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipFile
import java.io.InterruptedIOException
import app.com.tmlpocket.feature.releases.TmlRelease
import app.com.tmlpocket.feature.releases.TmlReleaseClient
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.json.JSONObject
import org.tukaani.xz.XZInputStream

object AssetBootstrap {
    private const val TAG = "tMLPocketCoreClr"
    private const val LAUNCHER_ASSET = "launcher"
    private const val VERIFIED_STAMP_FILE = ".verified-stamp.json"
    internal val cryptoLibraryMode = OsConstants.S_IRUSR or OsConstants.S_IXUSR

    private const val DOWNLOAD_REQUIRED = "请在设置 → 游戏与运行中下载 .NET 11 运行时"

    // Older APKs extracted the same signed-off files and recorded their sizes here.
    fun net11Installed(context: Context): Boolean {
        val runtime = DotnetRuntime.NET11_ARM64
        val root = File(context.filesDir, runtime.assets)
        val stamp = readVerifiedStamp(root) ?: return false
        val sizes = stamp.optJSONObject("sizes") ?: return false
        return sizes.length() > 0 && sizes.has(runtime.cryptoLibrary) && filesMatchSizes(root, sizes, sizes)
    }

    fun downloadNet11(context: Context, cancelled: () -> Boolean, progress: (String, Int) -> Unit) {
        val runtime = DotnetRuntime.NET11_ARM64
        require(runtime in DotnetRuntime.supported)
        val rid = "android-arm64"
        val digest = "9fc85212e1f348bb73dd05986be09436dcf8e610db37648e25cc6e96aae69683"
        val id = "microsoft.netcore.app.runtime.$rid"
        val url = "https://api.nuget.org/v3-flatcontainer/$id/${runtime.version}/$id.${runtime.version}.nupkg"
        val release = TmlRelease(11, runtime.version, id, false, url, -1, "sha256:$digest")
        val archive = TmlReleaseClient().download(release, File(context.cacheDir, id), cancelled) { done, total ->
            progress("正在下载 .NET 11 运行时", if (total > 0) (100 * done / total).toInt() else -1)
        }
        try {
            progress("正在安装 .NET 11 运行时", 100)
            withLauncherLock(context) {
                val text = context.assets.open("${runtime.assets}/file-sha256.json").bufferedReader().use { it.readText() }
                val manifest = JSONObject(text)
                val staging = createStagingDirectory(context.filesDir, "net11.staging", "无法创建运行时暂存目录")
                try {
                    ZipFile(archive).use { zip ->
                        for (relative in manifest.keys()) {
                            if (cancelled()) throw InterruptedIOException("已取消")
                            val file = File(staging, relative)
                            val entry = when {
                                '/' !in relative -> relative // Package license and notices.
                                relative.endsWith(".so") -> "runtimes/$rid/native/${file.name}"
                                else -> "runtimes/$rid/lib/net11.0/${file.name}"
                            }
                            file.parentFile?.mkdirs()
                            zip.getInputStream(requireNotNull(zip.getEntry(entry)) { "Missing $entry" }).use { input ->
                                file.outputStream().use { out ->
                                    if (relative == runtime.cryptoLibrary) Os.fchmod(out.fd, cryptoLibraryMode)
                                    input.copyTo(out)
                                }
                            }
                            if (relative.endsWith(".so") && relative != runtime.cryptoLibrary) {
                                check(file.setExecutable(true, true))
                            }
                        }
                    }
                    check(runtimeIsReady(staging, manifest)) { "解压后的 .NET 运行时校验失败" }
                    writeVerifiedStamp(staging, manifest, currentApkStamp(context), sha256(text.toByteArray()), File(staging, runtime.cryptoLibrary))
                    check(File(staging, VERIFIED_STAMP_FILE).isFile)
                    if (cancelled()) throw InterruptedIOException("已取消")
                    replaceDirectory(staging, File(context.filesDir, runtime.assets))
                } finally {
                    deleteTreeBestEffort(staging)
                }
            }
        } finally {
            archive.delete()
        }
    }

    @Synchronized
    fun migrateTouchMod(userData: File) = LegacyTouchMod.migrate(userData)

    fun prepareLauncher(context: Context, runtime: DotnetRuntime): Pair<File, File> =
        withLauncherLock(context) { prepareLauncherAssets(context, runtime) }

    @Synchronized
    private fun <T> withLauncherLock(context: Context, action: () -> T): T {
        context.filesDir.mkdirs()
        return FileOutputStream(File(context.filesDir, "launcher-assets.lock"), true).channel.use { channel ->
            channel.lock().use { action() }
        }
    }

    private fun prepareLauncherAssets(context: Context, runtime: DotnetRuntime): Pair<File, File> {
        val runtimeRoot = File(context.filesDir, runtime.assets)
        val launcherRoot = File(context.filesDir, "launcher")
        val apkStamp = currentApkStamp(context)
        val runtimeManifestText = context.assets.open("${runtime.assets}/file-sha256.json").bufferedReader().use { it.readText() }
        val runtimeManifest = JSONObject(runtimeManifestText)
        val runtimeManifestDigest = sha256(runtimeManifestText.toByteArray(Charsets.UTF_8))
        val cryptoTarget = File(runtimeRoot, runtime.cryptoLibrary)

        if (runtimeMatchesStamp(runtimeRoot, runtimeManifest, apkStamp, runtimeManifestDigest, cryptoTarget)) {
            android.util.Log.i(TAG, "Runtime verified via stamp (${runtimeManifest.length()} files)")
        } else {
            val packagedCryptoDigest = if (runtime == DotnetRuntime.NET10) {
                context.assets.open("runtime/${cryptoTarget.name}").use(::sha256)
            } else {
                null
            }
            if (!runtimeIsReady(runtimeRoot, runtimeManifest, runtime.cryptoLibrary, packagedCryptoDigest)) {
                check(runtime != DotnetRuntime.NET11_ARM64) { DOWNLOAD_REQUIRED }
                val staging = createStagingDirectory(context.filesDir, "runtime.staging", "无法创建运行时暂存目录")
                try {
                    val extractedDigests = extractRuntime(context, staging, runtime)
                    check(runtimeManifestMatchesDigests(runtimeManifest, extractedDigests)) {
                        "解压后的 .NET 运行时校验失败"
                    }
                    replaceDirectory(staging, runtimeRoot)
                } catch (failure: Throwable) {
                    deleteTreeBestEffort(staging)
                    throw failure
                }
            }
            android.util.Log.i(TAG, "Runtime integrity verified (${runtimeManifest.length()} files)")
            if (runtime == DotnetRuntime.NET10) installAndroidCrypto(context, cryptoTarget, packagedCryptoDigest)
            writeVerifiedStamp(runtimeRoot, runtimeManifest, apkStamp, runtimeManifestDigest, cryptoTarget)
        }
        val packagedManifestText =
            context.assets.open("$LAUNCHER_ASSET/manifest.json").bufferedReader().use {
                it.readText().removePrefix("\uFEFF")
            }
        val packagedManifest = JSONObject(packagedManifestText)
        val launcherManifestDigest = sha256(packagedManifestText.toByteArray(Charsets.UTF_8))
        val launcherFiles = packagedManifest.optJSONObject("files")
        if (launcherFiles == null || !launcherMatchesStamp(launcherRoot, packagedManifest, launcherFiles, apkStamp, launcherManifestDigest)) {
            if (!launcherAssetsAreReady(launcherRoot, packagedManifest)) {
                val staging = createStagingDirectory(context.filesDir, "launcher.staging", "无法创建启动器暂存目录")
                try {
                    copyAssetTree(context, LAUNCHER_ASSET, staging)
                    check(launcherAssetsAreReady(staging, packagedManifest)) { "启动器文件校验失败" }
                    replaceDirectory(staging, launcherRoot)
                } catch (failure: Throwable) {
                    deleteTreeBestEffort(staging)
                    throw failure
                }
            }
            if (launcherFiles != null) {
                writeVerifiedStamp(launcherRoot, launcherFiles, apkStamp, launcherManifestDigest, cryptoTarget = null)
            }
        }
        val assembly = File(launcherRoot, packagedManifest.getString("assembly"))
        check(assembly.canonicalFile.parentFile == launcherRoot.canonicalFile && assembly.isFile) {
            "启动器程序集不存在或路径无效"
        }
        return runtimeRoot to launcherRoot
    }

    fun prepare(context: Context, arguments: Array<String>, runtime: DotnetRuntime,
                textureProgress: (String, Int, Int) -> Boolean = { _, _, _ -> true }): PreparedGame {
        val storage = GameStorage(context)
        val installer = GamePackageInstaller(storage.packageRoot)
        val installed =
            installer.installation(storage.instances().versionId())
                ?: error("请先导入 Terraria 资源包和 tModLoader 发行包")
        val controlArt = MobileTerrariaPackage.requireLaunchArt(
            context, installed, installer
        )
        val textureCache = controlArt?.let {
            MobileTerrariaConverter.prepareTextureCache(context, installed.terrariaRoot, textureProgress)
        }
        val (runtimeRoot, launcherRoot) = prepareLauncher(context, runtime)
        val assembly = File(launcherRoot, "MobileLauncher.Host.dll")
        val userData = storage.userData().apply { mkdirs() }
        migrateTouchMod(userData)
        return PreparedGame(
            assemblyPath = assembly.absolutePath,
            runtimeRoot = runtimeRoot.absolutePath,
            workingDirectory = installed.tmlRoot.absolutePath,
            arguments = arrayOf("-tmlsavedirectory", userData.absolutePath) + arguments,
            tmlVersion = installed.version,
            tmlAssembly = File(installed.tmlRoot, "tModLoader.dll").absolutePath,
            contentDirectory = installed.contentRoot.absolutePath,
            terrariaDirectory = installed.terrariaRoot.absolutePath,
            terrariaSource = installed.terrariaSource,
            textureCacheDirectory = textureCache?.absolutePath,
            controlArtDirectory = controlArt?.absolutePath.orEmpty(),
            layoutArtDirectory = installer.layoutControlArt("pe")?.absolutePath.orEmpty(),
            userDataDirectory = userData.absolutePath,
        )
    }

    private fun runtimeIsReady(
        root: File,
        manifest: JSONObject,
        alternatePath: String? = null,
        alternateDigest: String? = null,
    ): Boolean {
        if (!root.isDirectory || manifest.length() == 0) return false
        return manifest.keys().asSequence().all { relative ->
            val file = File(root, relative)
            val actual = if (file.isFile) sha256(file) else null
            val expected = manifest.getString(relative)
            // NET10 replaces the shipped Android crypto library with a patched asset; accept either digest.
            val valid = actual != null && (
                actual.equals(expected, ignoreCase = true) ||
                    (alternatePath != null &&
                        alternateDigest != null &&
                        relative == alternatePath &&
                        actual.equals(alternateDigest, ignoreCase = true))
            )
            if (!valid) android.util.Log.w(TAG, "Runtime file missing or changed: $relative")
            valid
        }
    }

    private fun installAndroidCrypto(context: Context, target: File, precomputedDigest: String? = null) {
        val asset = "runtime/${target.name}"
        val packagedDigest = precomputedDigest ?: context.assets.open(asset).use(::sha256)
        if (target.isFile && sha256(target) == packagedDigest) return
        val pending = File.createTempFile(".android-crypto-", ".tmp", target.parentFile)
        try {
            pending.outputStream().use { output ->
                Os.fchmod(output.fd, cryptoLibraryMode)
                context.assets.open(asset).use { it.copyTo(output) }
            }
            Files.move(pending.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            pending.delete()
        }
    }

    private fun currentApkStamp(context: Context): String = runCatching {
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val versionCode = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        "$versionCode:${info.lastUpdateTime}"
    }.getOrDefault("unknown")

    private fun runtimeMatchesStamp(
        root: File,
        manifest: JSONObject,
        apkStamp: String,
        manifestDigest: String,
        cryptoTarget: File,
    ): Boolean {
        if (!root.isDirectory || manifest.length() == 0 || !cryptoTarget.isFile) return false
        val stamp = readVerifiedStamp(root) ?: return false
        if (stamp.optString("apkStamp") != apkStamp || stamp.optString("manifestSha256") != manifestDigest) return false
        val cryptoSize = stamp.optLong("cryptoSize", -1L)
        if (cryptoSize <= 0L || cryptoTarget.length() != cryptoSize) return false
        return filesMatchSizes(root, manifest, stamp.optJSONObject("sizes") ?: return false)
    }

    private fun launcherMatchesStamp(
        root: File,
        manifest: JSONObject,
        files: JSONObject,
        apkStamp: String,
        manifestDigest: String,
    ): Boolean {
        if (manifest.optInt("formatVersion") != 3 || !root.isDirectory || files.length() == 0) return false
        val stamp = readVerifiedStamp(root) ?: return false
        if (stamp.optString("apkStamp") != apkStamp || stamp.optString("manifestSha256") != manifestDigest) return false
        return filesMatchSizes(root, files, stamp.optJSONObject("sizes") ?: return false)
    }

    private fun filesMatchSizes(root: File, manifest: JSONObject, sizes: JSONObject): Boolean {
        if (sizes.length() != manifest.length()) return false
        return manifest.keys().asSequence().all { relative ->
            val expected = sizes.optLong(relative, -1L)
            if (expected < 0L) return@all false
            val file = File(root, relative)
            file.isFile && file.length() == expected
        }
    }

    private fun readVerifiedStamp(root: File): JSONObject? = runCatching {
        val file = File(root, VERIFIED_STAMP_FILE)
        if (!file.isFile) return null
        JSONObject(file.readText(Charsets.UTF_8))
    }.getOrNull()

    private fun writeVerifiedStamp(
        root: File,
        manifest: JSONObject,
        apkStamp: String,
        manifestDigest: String,
        cryptoTarget: File?,
    ) {
        runCatching {
            val sizes = JSONObject()
            manifest.keys().forEach { relative ->
                sizes.put(relative, File(root, relative).length())
            }
            val stamp = JSONObject()
                .put("apkStamp", apkStamp)
                .put("manifestSha256", manifestDigest)
                .put("sizes", sizes)
            if (cryptoTarget != null && cryptoTarget.isFile) {
                stamp.put("cryptoSize", cryptoTarget.length())
            }
            val tmp = File(root, "$VERIFIED_STAMP_FILE.tmp")
            val target = File(root, VERIFIED_STAMP_FILE)
            tmp.writeText(stamp.toString(), Charsets.UTF_8)
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun launcherAssetsAreReady(root: File, manifest: JSONObject): Boolean {
        if (manifest.optInt("formatVersion") != 3) return false
        val files = manifest.optJSONObject("files") ?: return false
        val rootPrefix = root.canonicalPath + File.separator
        return files.length() > 0 &&
            files.keys().asSequence().all { relative ->
                val file = File(root, relative)
                file.canonicalPath.startsWith(rootPrefix) &&
                    file.isFile &&
                    sha256(file).equals(files.getString(relative), ignoreCase = true)
            }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun sha256(file: File): String = file.inputStream().use(::sha256)

    private fun sha256(input: java.io.InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun runtimeManifestMatchesDigests(
        manifest: JSONObject,
        extractedDigests: Map<String, String>,
    ): Boolean {
        if (manifest.length() == 0) return false
        return manifest.keys().asSequence().all { relative ->
            val actual = extractedDigests[relative]
            val expected = manifest.getString(relative)
            val valid = actual != null && actual.equals(expected, ignoreCase = true)
            if (!valid) android.util.Log.w(TAG, "Extracted runtime file missing or mismatched: $relative")
            valid
        }
    }

    private fun extractRuntime(
        context: Context,
        targetRoot: File,
        runtime: DotnetRuntime,
    ): Map<String, String> {
        val rootCanonical = targetRoot.canonicalFile
        val rootPrefix = rootCanonical.path + File.separator
        val extractedDigests = HashMap<String, String>()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        val digest = MessageDigest.getInstance("SHA-256")
        TarArchiveInputStream(XZInputStream(BufferedInputStream(context.assets.open(runtime.archive)))).use { tar ->
            while (true) {
                val entry = tar.nextEntry ?: break
                val name = entry.name.removePrefix("dotnet/")
                if (name.isEmpty()) continue
                val output = File(targetRoot, name)
                require(output.canonicalFile.path.startsWith(rootPrefix)) {
                    "runtime archive contains an unsafe path: ${entry.name}"
                }
                if (entry.isDirectory) {
                    output.mkdirs()
                } else if (!entry.isSymbolicLink && !entry.isLink) {
                    output.parentFile?.mkdirs()
                    digest.reset()
                    FileOutputStream(output).use { stream ->
                        // Remove write permission before publishing any executable content.
                        if (name == runtime.cryptoLibrary) Os.fchmod(stream.fd, cryptoLibraryMode)
                        BufferedOutputStream(stream).use { buffered ->
                            while (true) {
                                val count = tar.read(buffer)
                                if (count < 0) break
                                digest.update(buffer, 0, count)
                                buffered.write(buffer, 0, count)
                            }
                        }
                    }
                    if (name != runtime.cryptoLibrary && (name == "dotnet" || name.endsWith(".so"))) {
                        require(output.setExecutable(true, false)) {
                            "failed to mark runtime file executable: ${output.absolutePath}"
                        }
                    }
                    extractedDigests[name] = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
                }
            }
        }
        return extractedDigests
    }

    private fun copyAssetTree(context: Context, assetPath: String, target: File) {
        val children = context.assets.list(assetPath).orEmpty()
        if (children.isEmpty()) {
            target.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input ->
                FileOutputStream(target).use { outputStream -> input.copyTo(outputStream) }
            }
            return
        }

        for (child in children) {
            copyAssetTree(context, "$assetPath/$child", File(target, child))
        }
    }

    private fun createStagingDirectory(parent: File, prefix: String, errorLabel: String): File {
        if (!parent.isDirectory && !parent.mkdirs()) {
            val freeMiB = parent.usableSpace / (1024L * 1024L)
            error("$errorLabel（可用空间 ${freeMiB} MiB）")
        }
        // Best-effort cleanup of leftover staging dirs from interrupted runs without blocking fresh staging.
        parent.listFiles()?.forEach { child ->
            if (child.name == prefix || child.name.startsWith("$prefix.")) {
                deleteTreeBestEffort(child)
            }
        }
        return try {
            Files.createTempDirectory(parent.toPath(), "$prefix.").toFile()
        } catch (failure: Exception) {
            val freeMiB = parent.usableSpace / (1024L * 1024L)
            throw IllegalStateException("$errorLabel（可用空间 ${freeMiB} MiB）：${failure.message}", failure)
        }
    }

    private fun deleteTreeBestEffort(root: File) {
        runCatching {
            if (!root.exists()) return
            root.walkBottomUp().forEach { entry ->
                if (!entry.canWrite()) entry.setWritable(true, false)
                entry.delete()
            }
        }
    }

    private fun replaceDirectory(staging: File, target: File) {
        if (target.exists()) deleteTreeBestEffort(target)
        Files.move(staging.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
    }
}
