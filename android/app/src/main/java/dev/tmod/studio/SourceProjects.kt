package dev.tmod.studio

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import app.com.tmlpocket.feature.installation.GameStorage
import java.io.File
import java.nio.file.Files

internal class SourceProjects(private val context: Context) {
    private val root = File(GameStorage(context).userData(), "ModSources")
    private val workspace = Workspace(context)

    private fun directory(): File {
        check(!Files.isSymbolicLink(root.toPath()) && (root.isDirectory || root.mkdirs())) { "无法访问当前实例的 ModSources" }
        return root
    }

    fun list(): List<File> = requireNotNull(directory().listFiles()) { "无法读取源码目录" }
        .filter { !it.name.startsWith('.') && !Files.isSymbolicLink(it.toPath()) && File(it, "build.txt").isFile }
        .sortedBy { it.name.lowercase() }

    fun create(name: String) {
        require(name.matches(Regex("[A-Za-z_][A-Za-z0-9_]{0,63}"))) { "内部名须以字母或下划线开头，只能包含字母、数字和下划线" }
        publish(name) { workspace.scaffold(it, name) }
    }

    fun import(uri: Uri) {
        val source = requireNotNull(DocumentFile.fromTreeUri(context, uri))
        require(source.findFile("build.txt")?.isFile == true) { "请选择含有 build.txt 的源码项目目录" }
        publish(requireNotNull(source.name)) { workspace.copyTree(source, it) }
    }

    private fun publish(name: String, fill: (DocumentFile) -> Unit) {
        require(name.isNotBlank() && !name.startsWith('.') && name.none { it == '/' || it == '\\' || it.code < 32 }) { "项目目录名无效" }
        val parent = directory()
        val dest = File(parent, name)
        check(!dest.exists()) { "当前实例已有同名项目" }
        val temp = Files.createTempDirectory(parent.toPath(), ".import-").toFile()
        try {
            fill(DocumentFile.fromFile(temp))
            check(File(temp, "build.txt").isFile) { "项目缺少 build.txt" }
            Files.move(temp.toPath(), dest.toPath())
        } finally {
            temp.deleteRecursively()
        }
    }
}
