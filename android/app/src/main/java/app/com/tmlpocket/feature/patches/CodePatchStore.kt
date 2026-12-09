package app.com.tmlpocket.feature.patches

import app.com.tmlpocket.feature.mods.ModRepository
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest
import java.util.zip.ZipFile
import org.json.JSONArray
import org.json.JSONObject

/** All code and trust selections live in app-private storage for the selected instance. */
internal class CodePatchStore(private val directory: File) {
    private val packages = File(directory, "packages")
    private val payloads = File(directory, "payloads")
    private val status = File(directory, "status")

    fun import(file: File, filename: String) {
        require(file.length() in 1..MAX_BYTES) { "Invalid patch size" }
        payloads.mkdirs()
        val stage = Files.createTempDirectory(payloads.toPath(), ".import-").toFile()
        try {
            val manifest = if (filename.endsWith(".cs", true)) {
                val text = file.readText().removePrefix("\uFEFF")
                val match = attribute.find(text) ?: error("Expected [assembly: PocketPatch(...)]")
                val args = literal.findAll(match.groupValues[1]).map { it.groupValues[1] }.toList()
                require(args.size in 4..6)
                val options = text.lineSequence().map { it.trimStart() }.firstOrNull { it.startsWith("// pocket-settings:") }
                    ?.let { JSONArray(it.substringAfter(':')) } ?: JSONArray()
                File(stage, "Patch.cs").writeText(text)
                JSONObject().put("format", 2).put("apiVersion", 1).put("id", args[0]).put("name", args[1])
                    .put("version", args[2]).put("scope", if (args.getOrNull(4).isNullOrEmpty()) "game" else "mod")
                    .put("targetMod", args.getOrNull(4).orEmpty()).put("sources", JSONArray(listOf("Patch.cs")))
                    .put("patches", JSONArray().put(JSONObject().put("id", "main").put("entryPoint", args[3])
                        .put("settings", options).put("targetModVersions", JSONArray(args.drop(5).filter { it.isNotEmpty() }))))
            } else unpack(file, stage)
            require(manifest.getInt("format") == 2 && manifest.getInt("apiVersion") == 1) { "Unsupported patch format or API" }
            val id = manifest.getString("id")
            require(idPattern.matches(id) && manifest.getString("name").isNotBlank() && manifest.getString("version").isNotBlank())
            val scope = manifest.getString("scope")
            val mod = manifest.optString("targetMod")
            require(scope == "game" && mod.isEmpty() || scope == "mod" && mod.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")))
            val features = manifest.getJSONArray("patches")
            require(features.length() in 1..64)
            val ids = mutableSetOf<String>()
            val normalized = JSONArray()
            for (i in 0 until features.length()) {
                val item = features.getJSONObject(i)
                val key = item.getString("id")
                require(idPattern.matches(key) && ids.add(key))
                val sources = item.optJSONArray("sources") ?: manifest.optJSONArray("sources") ?: JSONArray()
                val assembly = item.optString("assembly", manifest.optString("assembly"))
                require((sources.length() > 0) != assembly.isNotEmpty()) { "Specify sources or assembly" }
                val paths = (0 until sources.length()).map { sources.getString(it) }
                require(paths.distinct().size == paths.size)
                for (path in paths + listOf(assembly).filter { it.isNotEmpty() }) {
                    require(validPath(path) && File(stage, path).isFile && path.endsWith(if (assembly.isEmpty()) ".cs" else ".dll", true))
                }
                val entry = item.getString("entryPoint")
                require(entry.matches(Regex("[A-Za-z_][A-Za-z0-9_.+]*")))
                val targetVersion = item.optString("targetVersion", manifest.optString("targetVersion"))
                require(targetVersion.isEmpty() || targetVersion.matches(Regex("""v?[0-9]+(?:\.[0-9]+){0,3}"""))) { "Invalid tModLoader version" }
                val versions = item.optJSONArray("targetModVersions") ?: JSONArray()
                for (j in 0 until versions.length()) require(scope == "mod" && versions.getString(j).matches(Regex("[0-9]+(\\.[0-9]+){1,3}")))
                val schema = if (item.has("settings")) item.getJSONArray("settings") else JSONArray()
                val defaults = PatchOptions.validate(schema)
                normalized.put(JSONObject().put("settings", schema).put("values", defaults).put("id", "code:$id:$key").put("scope", scope).put("targetMod", mod)
                    .put("targetModVersions", versions).put("targetModVersion", (0 until versions.length()).joinToString(" / ") { versions.getString(it) })
                    .put("targetVersion", targetVersion)
                    .put("entryPoint", entry).put("sources", sources).put("assembly", assembly)
                    .put("name", item.optString("name", manifest.getString("name"))).put("version", manifest.getString("version"))
                    .put("description", item.optString("description", manifest.optString("description")))
                    .put("author", manifest.optString("author")).put("codePatch", true).put("enabled", false))
            }
            val digest = file.inputStream().use { input ->
                val hash = MessageDigest.getInstance("SHA-256")
                val buf = ByteArray(65536)
                while (true) { val n = input.read(buf); if (n < 0) break; hash.update(buf, 0, n) }
                hash.digest().joinToString("") { "%02x".format(it) }
            }
            val destination = File(payloads, digest)
            if (!destination.exists()) Files.move(stage.toPath(), destination.toPath(), ATOMIC_MOVE)
            val record = File(packages, "$id.json")
            val previous = if (record.exists()) JSONObject(record.readText()) else null
            if (previous?.optString("revision") == digest) return
            ModRepository.write(record, JSONObject().put("revision", digest).put("features", normalized).toString())
        } finally { stage.deleteRecursively() }
    }

    private fun unpack(file: File, stage: File): JSONObject = ZipFile(file).use { zip ->
        var bytes = 0L
        require(zip.size() in 1..128)
        val seen = mutableSetOf<String>()
        for (entry in zip.entries()) {
            val name = entry.name.removeSuffix("/")
            require(validPath(name) && seen.add(name.lowercase())) { "Invalid or duplicate patch path" }
            if (entry.isDirectory) continue
            val dest = File(stage, name)
            dest.parentFile!!.mkdirs()
            zip.getInputStream(entry).use { src -> dest.outputStream().use { out ->
                val buf = ByteArray(16384)
                while (true) {
                    val n = src.read(buf)
                    if (n < 0) break
                    bytes += n
                    require(bytes <= MAX_BYTES) { "Patch exceeds unpacked size limit" }
                    out.write(buf, 0, n)
                }
            } }
        }
        val manifest = File(stage, "manifest.json")
        require(manifest.isFile && manifest.length() <= 65536)
        JSONObject(manifest.readText())
    }

    fun list(): List<JSONObject> = packages.listFiles().orEmpty().filter { it.extension == "json" }.sortedBy { it.name }.flatMap {
        val record = JSONObject(it.readText())
        val features = record.getJSONArray("features")
        List(features.length()) { index ->
            val item = features.getJSONObject(index)
            val rev = record.getString("revision")
            val result = File(status, item.getString("id").replace(':', '_') + "-" + rev + ".json")
            item.put("revision", rev).put("root", File(payloads, rev).absolutePath).put("statusFile", result.absolutePath)
            if (item.optBoolean("enabled") && result.isFile) item.put("lastRun", JSONObject(result.readText()))
            item
        }
    }

    fun toggle(id: String, enabled: Boolean, revision: String) {
        val file = recordFile(id)
        val record = JSONObject(file.readText())
        require(!enabled || record.getString("revision") == revision) { "Review the imported patch before enabling it" }
        val features = record.getJSONArray("features")
        val feature = (0 until features.length()).map(features::getJSONObject).single { it.getString("id") == id }
        feature.put("enabled", enabled)
        ModRepository.write(file, record.toString())
    }

    fun configure(id: String, revision: String, values: JSONObject) {
        val file = recordFile(id)
        val record = JSONObject(file.readText())
        require(record.getString("revision") == revision) { "Patch has changed" }
        val features = record.getJSONArray("features")
        val feature = (0 until features.length()).map(features::getJSONObject).single { it.getString("id") == id }
        feature.put("values", PatchOptions.validate(feature.getJSONArray("settings"), values))
        ModRepository.write(file, record.toString())
    }

    fun delete(id: String) {
        val file = recordFile(id)
        val record = JSONObject(file.readText())
        val items = record.getJSONArray("features")
        val index = (0 until items.length()).single { items.getJSONObject(it).getString("id") == id }
        items.remove(index)
        if (items.length() == 0) check(file.delete()) else ModRepository.write(file, record.toString())
    }

    private fun recordFile(id: String): File {
        val parts = id.split(':')
        require(parts.size == 3 && parts[0] == "code" && parts.drop(1).all(idPattern::matches))
        return File(packages, parts[1] + ".json")
    }

    fun plan(version: String, bundled: List<JSONObject> = emptyList()): String {
        val installed = list()
        // A launch starts after the previous game exited, so old payloads can be retired here.
        val revisions = installed.mapTo(mutableSetOf()) { it.getString("revision") }
        payloads.listFiles().orEmpty().filter { it.name.matches(digestPattern) && it.name !in revisions }
            .forEach { it.deleteRecursively() }
        val reports = installed.mapTo(mutableSetOf()) { it.getString("statusFile") }
        status.listFiles().orEmpty().filter { it.extension == "json" && it.absolutePath !in reports }.forEach { it.delete() }
        // An enabled built-in takes precedence over its previously imported standalone package.
        val bundledImports = bundled.mapTo(mutableSetOf()) { it.getString("importId") }
        val selected = bundled + installed.filter { it.optBoolean("enabled") && it.getString("id") !in bundledImports }
        if (selected.isEmpty()) return ""
        status.mkdirs()
        val active = selected.filter { item ->
            val target = item.optString("targetVersion").removePrefix("v").trimEnd('.')
            val actual = version.removePrefix("v")
            val match = target.isEmpty() || actual == target || actual.startsWith("$target.")
            val report = File(item.getString("statusFile"))
            ModRepository.write(report, JSONObject().put("state", if (match) "pending" else "skipped")
                .put("message", if (match) "" else "tModLoader version mismatch").toString())
            match
        }
        if (active.isEmpty()) return ""
        val path = File(directory, "launch-plan.json")
        ModRepository.write(path, JSONArray(active).toString())
        return path.absolutePath
    }

    companion object {
        private const val MAX_BYTES = 16L * 1024 * 1024
        private val digestPattern = Regex("[0-9a-f]{64}")
        private val idPattern = Regex("[a-zA-Z0-9_-][a-zA-Z0-9._-]{0,79}")
        private val literal = Regex(""""([^"\\\r\n]*)"""")
        private val attribute = Regex("""(?m)^\s*\[assembly:\s*(?:Pocket\.Patches\.)?PocketPatch(?:Attribute)?\s*\(\s*((?:"[^"\\\r\n]*"\s*,\s*){3,5}"[^"\\\r\n]*")\s*\)\s*\]""")
        private fun validPath(path: String) = path.length in 1..200 && path.split('/').all { it.matches(Regex("[A-Za-z0-9_-][A-Za-z0-9_.-]{0,100}")) }
    }
}
