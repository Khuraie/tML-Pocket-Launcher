package dev.tmod.studio

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.documentfile.provider.DocumentFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest

data class Project(val name: String, val key: String, val sample: Boolean, val warning: String = "")
data class Entry(val path: String, val directory: Boolean) { val name get() = path.substringAfterLast('/') }
data class Source(val text: String, val version: String)

internal class Workspace(private val context: Context) {
    private val prefs = context.getSharedPreferences("workspace", Context.MODE_PRIVATE)
    private lateinit var root: DocumentFile

    fun restore(): Project {
        val saved = prefs.getString("tree", null)
        if (saved != null) runCatching {
            val tree = tree(Uri.parse(saved))
            root = prefs.getString("child", "")!!.takeIf { it.isNotEmpty() }?.let { tree.findFile(it) ?: error("项目已移动") } ?: tree
            check(root.isDirectory && root.canRead())
            return project(false)
        }
        val sample = File(context.filesDir, "Starfall")
        if (!sample.exists()) {
            val pending = File(context.filesDir, "sample-staging")
            pending.deleteRecursively()
            check(pending.mkdir())
            scaffold(DocumentFile.fromFile(pending), sample.name)
            check(pending.renameTo(sample))
        }
        root = DocumentFile.fromFile(sample)
        return project(true).copy(warning = if (saved != null) "上次的项目无法访问，请重新选择目录" else "")
    }

    private fun project(sample: Boolean) = Project(root.name ?: "模组项目", root.uri.toString(), sample)
    fun openLocal(dir: File): Project {
        require(dir.isDirectory && File(dir, "build.txt").isFile) { "源码项目已移动或缺少 build.txt" }
        root = DocumentFile.fromFile(dir)
        return project(false)
    }
    private fun tree(uri: Uri) = requireNotNull(DocumentFile.fromTreeUri(context, uri)) { "目录不可访问" }

    fun select(uri: Uri, action: String, name: String): Project {
        val parent = tree(uri)
        val child = when (action) {
            "export" -> requireNotNull(root.name)
            "new" -> name
            else -> ""
        }
        val selected = if (action == "open") {
            require(parent.findFile("build.txt")?.isFile == true) { "请选择包含 build.txt 的模组项目目录" }
            parent
        } else {
            require(child.matches(Regex("[A-Za-z_][A-Za-z0-9_]{0,63}"))) { "内部名只能用字母、数字及下划线，不能以数字开头" }
            val dest = create(parent, child, true)
            try {
                if (action == "export") copyTree(root, dest) else scaffold(dest, child)
            } catch (e: Exception) { dest.delete(); throw e }
            dest
        }
        root = selected
        prefs.edit().putString("tree", uri.toString()).putString("child", child).apply()
        return project(false)
    }

    fun list(path: String): List<Entry> = resolve(path).listFiles().mapNotNull { file ->
        file.name?.takeUnless { it.startsWith('.') || it in setOf("bin","obj","compile_temp") }?.let {
            Entry(join(path, it), file.isDirectory)
        }
    }.sortedWith(compareBy<Entry> { !it.directory }.thenBy { it.name.lowercase() })

    fun add(parent: String, name: String, dir: Boolean): String {
        validate(name)
        create(resolve(parent), name, dir)
        return join(parent, name)
    }

    private fun join(parent: String, name: String) = if (parent.isEmpty()) name else "$parent/$name"
    private fun validate(name: String) = require(name.isNotBlank() && name !in listOf(".", "..") &&
        name.none { it == '/' || it == '\\' || it.code < 32 }) { "文件名无效" }
    private fun resolve(path: String): DocumentFile = if (path.isEmpty()) root else
        path.split('/').fold(root) { dir, name ->
            validate(name)
            dir.findFile(name) ?: error("找不到 $path，请刷新目录")
        }

    private fun create(parent: DocumentFile, name: String, dir: Boolean): DocumentFile {
        require(parent.isDirectory && parent.findFile(name) == null) { "目录不可用或已有同名文件" }
        if (parent.uri.scheme == "file") {
            val out = File(parent.uri.path!!, name)
            check(if (dir) out.mkdir() else out.createNewFile()) { "创建失败" }
            return DocumentFile.fromFile(out)
        }
        val file = (if (dir) parent.createDirectory(name) else parent.createFile("application/octet-stream", name))
            ?: error("创建失败，请检查目录写入权限")
        if (file.name != name && (!file.renameTo(name) || file.name != name)) {
            file.delete()
            error("目录服务无法使用指定文件名")
        }
        return file
    }

    private val limit = 2 * 1024 * 1024
    private fun bytes(file: DocumentFile): ByteArray {
        require(file.isFile && file.length() <= limit) { "请选择 2 MiB 以内的文本文件" }
        return requireNotNull(context.contentResolver.openInputStream(file.uri)).use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(out.size() + count <= limit) { "文件超过 2 MiB" }
                out.write(buffer, 0, count)
            }
            out.toByteArray()
        }
    }

    private fun version(raw: ByteArray) = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(raw), Base64.NO_WRAP)
    fun read(path: String): Source {
        val raw = bytes(resolve(path))
        val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw)).toString()
        require('\u0000' !in text) { "此文件不是 UTF-8 文本" }
        return Source(text, version(raw))
    }

    fun save(path: String, expected: String, text: String): String {
        val file = resolve(path)
        val raw = text.toByteArray()
        require(raw.size <= limit) { "文件超过 2 MiB" }
        check(version(bytes(file)) == expected) { "磁盘文件已被修改。请保留编辑内容后重新打开文件。" }
        write(file, raw)
        check(bytes(file).contentEquals(raw)) { "写入未完成，编辑内容已保留" }
        return version(raw)
    }

    private fun write(file: DocumentFile, raw: ByteArray) {
        requireNotNull(context.contentResolver.openOutputStream(file.uri, "rwt")) { "文件无法写入" }.use { it.write(raw) }
    }
    internal fun copyTree(from: DocumentFile, to: DocumentFile) {
        for (entry in from.listFiles()) {
            val leaf = requireNotNull(entry.name)
            validate(leaf)
            if (leaf.startsWith('.') || leaf in setOf("bin", "obj", "compile_temp")) continue
            val dest = create(to, leaf, entry.isDirectory)
            if (entry.isDirectory) copyTree(entry, dest) else {
                requireNotNull(context.contentResolver.openInputStream(entry.uri)).use { input ->
                    requireNotNull(context.contentResolver.openOutputStream(dest.uri, "wt")).use { input.copyTo(it) }
                }
            }
        }
    }

    fun snapshotForBuild(): File {
        val name = requireNotNull(root.name)
        validate(name)
        val staging = java.nio.file.Files.createTempDirectory(context.cacheDir.toPath(), "studio-build-").toFile()
        fun copy(from: DocumentFile, to: File) {
            check(to.mkdir()) { "无法创建编译目录" }
            for (entry in from.listFiles()) {
                val leaf = requireNotNull(entry.name)
                validate(leaf)
                if (leaf.startsWith('.') || leaf in setOf("bin", "obj", "compile_temp")) continue
                val target = File(to, leaf)
                if (entry.isDirectory) copy(entry, target)
                else requireNotNull(context.contentResolver.openInputStream(entry.uri)).use { input ->
                    target.outputStream().use { input.copyTo(it) }
                }
            }
        }
        try {
            return File(staging, name).also { copy(root, it); check(File(it, "build.txt").isFile) { "项目缺少 build.txt" } }
        } catch (error: Exception) {
            staging.deleteRecursively()
            throw error
        }
    }

    internal fun scaffold(dir: DocumentFile, name: String) {
        fun text(parent: DocumentFile, file: String, source: String) = write(create(parent, file, false), source.toByteArray())
        text(dir, "build.txt", "displayName = $name\nauthor = Modder\nversion = 0.1\n")
        text(dir, "description.txt", "$name\n")
        text(dir, "$name.csproj", "<Project Sdk=\"Microsoft.NET.Sdk\">\n  <Import Project=\"..\\tModLoader.targets\" />\n</Project>\n")
        text(dir, "$name.cs", "using Terraria.ModLoader;\n\nnamespace @$name;\n\npublic class %sMod : Mod\n{\n}\n".format(name))
        val items = create(create(dir, "Content", true), "Items", true)
        val template = context.assets.open("Starblade.cs.template").bufferedReader().use { it.readText() }
        text(items, "Starblade.cs", template.replace("__MOD__", name))
    }
}
