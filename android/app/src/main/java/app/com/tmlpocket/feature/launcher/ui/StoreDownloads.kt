package app.com.tmlpocket.feature.launcher.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.com.tmlpocket.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal data class StoreTask(
    val id: Long,
    val method: String,
    val args: JSONObject,
    val name: String,
    val source: String,
    val instance: String,
    val status: String = "queued",
    val message: String = "",
    val modId: String = "",
    val downloadedBytes: Long = 0,
) {
    val active
        get() = status == "running" || status == "queued"

    val resumable
        get() = method == "download"

    fun save() =
        params(
            "id" to id,
            "method" to method,
            "params" to args,
            "name" to name,
            "source" to source,
            "instance" to instance,
            "status" to status,
            "message" to message,
            "installedModId" to modId,
            "downloadedBytes" to downloadedBytes,
        )
}

private val methods =
    setOf("download", "store.steam.download", "store.gog.download", "workshop.download")
private val statuses = setOf("queued", "running", "paused", "cancelled", "failed", "completed")
private const val TASK_HISTORY_LIMIT = 200

internal class StoreDownloads(private val prefs: SharedPreferences, private val ui: LauncherUi) {
    val tasks = mutableStateListOf<StoreTask>()
    var focused by mutableStateOf<Long?>(null)
    var cancelling by mutableStateOf<Long?>(null)
        private set

    val installed = mutableStateListOf<Pair<String, String>>()
    private var sequence = 0L

    init {
        val saved = runCatching { JSONArray(prefs.getString("tasks", "[]")) }.getOrNull()
        val restored = saved.objects().mapNotNull(::parseTask).distinctBy { it.id }
        sequence = restored.maxOfOrNull { it.id } ?: 0L
        tasks.addAll(restored)
        trimHistory()
    }

    private fun parseTask(entry: JSONObject): StoreTask? {
        val id = entry.optLong("id")
        val method = entry.optString("method")
        val args = entry.optJSONObject("params") ?: JSONObject()
        var status = entry.optString("status")
        if (
            method !in methods ||
                status !in statuses ||
                id !in 1L..9_007_199_254_740_991L ||
                entry.opt("name") !is String ||
                entry.opt("source") !is String
        )
            return null
        val validArgs =
            when (method) {
                "download" -> Regex("(?:gitee-)?[0-9]{1,19}").matches(args.optString("id"))
                "store.gog.download" -> args.optString("id").isNotEmpty()
                "workshop.download" ->
                    args.optInt("appId") in listOf(1281930, 105600) &&
                        (Regex("[0-9]{1,20}").matches(args.optString("id")) ||
                            args.optString("expectedMod").isNotBlank())
                else -> true
            }
        if (!validArgs) return null
        if (status == "running") status = if (method == "download") "paused" else "cancelled"
        return StoreTask(
            id,
            method,
            args,
            entry.optString("name"),
            entry.optString("source"),
            entry.optString("instance"),
            status,
            entry.optString("message"),
            entry.optString("installedModId"),
            entry.optLong("downloadedBytes"),
        )
    }

    fun importLegacy(records: List<JSONObject>) {
        val current = tasks.toList()
        val old = records.mapNotNull(::parseTask).distinctBy { it.id }
        val currentIds = current.mapTo(hashSetOf()) { it.id }
        sequence = maxOf(sequence, old.maxOfOrNull { it.id } ?: 0L)
        val merged =
            old.map {
                if (it.id in currentIds) it.copy(id = ++sequence) else it
            } + current
        tasks.clear()
        tasks.addAll(merged)
        save(importedLegacy = true)
    }

    private fun trimHistory() {
        if (tasks.size <= TASK_HISTORY_LIMIT) return
        val history = tasks.filter { !it.active && it.status != "paused" }
        if (history.size > TASK_HISTORY_LIMIT) {
            val expired = history.take(history.size - TASK_HISTORY_LIMIT).toHashSet()
            tasks.removeAll(expired)
            if (expired.any { it.id == focused }) focused = null
        }
    }

    private fun save(importedLegacy: Boolean = false) {
        trimHistory()
        val editor = prefs.edit().putString("tasks", JSONArray(tasks.map(StoreTask::save)).toString())
        if (importedLegacy) editor.putBoolean("legacyImported", true)
        editor.apply()
    }

    private fun replace(task: StoreTask) {
        val index = tasks.indexOfFirst { it.id == task.id }
        if (index >= 0) {
            tasks[index] = task
            save()
        }
    }

    fun matching(method: String, args: JSONObject): StoreTask? =
        tasks.find { task ->
            task.method == method &&
                task.instance == ui.state.optString("activeInstance") &&
                (task.active || method == "download" && task.status == "paused") &&
                when (method) {
                    "store.steam.download" -> true
                    "workshop.download" ->
                        task.args.optInt("appId") == args.optInt("appId") &&
                            if (task.args.has("id") && args.has("id"))
                                task.args.optString("id") == args.optString("id")
                            else
                                args.optString("expectedMod").isNotBlank() &&
                                    listOf("expectedMod", "minimumVersion", "expectedVersion").all {
                                        task.args.optString(it) == args.optString(it)
                                    }
                    else -> task.args.optString("id") == args.optString("id")
                }
        }

    fun enqueue(method: String, params: JSONObject, name: String, source: String) {
        require(method in methods)
        val show = method != "workshop.download" || params.optInt("appId") != 1281930
        matching(method, params)?.let {
            if (show) focused = it.id
            return
        }
        if (tasks.size >= TASK_HISTORY_LIMIT) {
            val oldest = tasks.indexOfFirst { !it.active && it.status != "paused" }
            if (oldest < 0) {
                ui.notify(ui.t("下载任务列表已满，请先完成或取消任务。"))
                return
            }
            tasks.removeAt(oldest)
        }
        val task =
            StoreTask(
                ++sequence,
                method,
                JSONObject(params.toString()),
                name,
                source,
                ui.state.optString("activeInstance"),
            )
        tasks.add(task)
        save()
        if (show) focused = task.id
    }

    fun enqueueModUpdates(updates: List<Pair<String, JSONObject>>) {
        val instance = ui.state.optString("activeInstance")
        val batchIds = hashSetOf<Pair<Int, String>>()
        val pending = updates.mapNotNull { (title, args) ->
            val key = args.getInt("appId") to args.getString("id")
            if (matching("workshop.download", args) != null || !batchIds.add(key)) {
                return@mapNotNull null
            }
            StoreTask(
                ++sequence,
                "workshop.download",
                JSONObject(args.toString()),
                title,
                "tModLoader 创意工坊",
                instance,
            )
        }
        if (pending.isNotEmpty()) {
            tasks.addAll(pending)
            save()
        }
    }

    fun retry(task: StoreTask) {
        if (task.active) return
        val other = matching(task.method, task.args)
        if (other != null && other.id != task.id) {
            focused = other.id
            return
        }
        tasks.removeAll { it.id == task.id }
        tasks.add(task.copy(status = "queued", message = ""))
        save()
        focused = task.id
    }

    fun remove(task: StoreTask) {
        if (task.active) return
        if (focused == task.id) focused = null
        tasks.removeAll { it.id == task.id }
        save()
    }

    fun clearRecords() {
        tasks.removeAll { !it.active }
        if (tasks.none { it.id == focused }) focused = null
        save()
    }

    suspend fun cancel(task: StoreTask) {
        val current = tasks.find { it.id == task.id } ?: return
        if (current.status == "queued") {
            replace(current.copy(status = if (current.resumable) "paused" else "cancelled"))
        } else if (current.status == "running" && cancelling != task.id) {
            cancelling = task.id
            try {
                ui.request("cancel", params("operation" to task.method, "taskId" to task.id))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                cancelling = null
                ui.notify(ui.t(e.message.orEmpty()))
            }
        }
    }

    suspend fun runQueue() {
        while (true) {
            val task =
                snapshotFlow {
                        if (
                            ui.state.optBoolean("busy") ||
                                ui.state.optString("activeInstance").isBlank()
                        )
                            null
                        else tasks.firstOrNull { it.status == "queued" }
                    }
                    .first { it != null } ?: continue
            if (
                task.instance.isNotEmpty() && ui.state.optString("activeInstance") != task.instance
            ) {
                replace(task.copy(status = "failed", message = "请切回原游戏实例后重试。"))
                continue
            }
            replace(task.copy(status = "running"))
            try {
                val result =
                    ui.request(task.method, JSONObject(task.args.toString()).put("taskId", task.id))
                        as? JSONObject
                val modId = result?.takeUnless { it.isNull("modId") }?.optString("modId").orEmpty()
                replace(
                    task.copy(
                        status = "completed",
                        modId = modId,
                        downloadedBytes = result?.optLong("downloadedBytes") ?: 0,
                    )
                )
                if (modId.isNotBlank()) installed.add(task.instance to modId)
                ui.notify(ui.t("{name} 已下载、校验并安装。").replace("{name}", task.name), "任务")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = e.message ?: "下载未完成，请重试。"
                val cancelled =
                    cancelling == task.id && ("取消" in error || error.contains("cancel", true))
                val status =
                    if (cancelled) {
                        if (task.resumable) "paused" else "cancelled"
                    } else "failed"
                replace(task.copy(status = status, message = error))
                if (!cancelled) ui.notify(ui.t(error))
            } finally {
                cancelling = null
            }
        }
    }
}

internal val LocalStoreDownloads =
    staticCompositionLocalOf<StoreDownloads> { error("StoreDownloadHost is required") }

@Composable
internal fun StoreDownloadHost(ui: LauncherUi, content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val queue =
        remember(ui) {
            StoreDownloads(
                context.getSharedPreferences("native-downloads", Context.MODE_PRIVATE),
                ui,
            )
        }
    LaunchedEffect(queue) {
        withFrameNanos {}
        StoreLegacyData.restore(context, ui, queue)
        queue.runQueue()
    }
    CompositionLocalProvider(LocalStoreDownloads provides queue) {
        content()
        val installed = queue.installed.firstOrNull()
        val dependencyMod =
            installed?.let { (instance, modId) ->
                if (ui.state.optString("activeInstance") == instance)
                    ui.state.optJSONArray("mods").objects().find { it.optString("id") == modId }
                else null
            }
        val missing =
            dependencyMod?.optJSONArray("dependencies").objects().filter {
                !it.optBoolean("optional") && it.optString("status") in setOf("missing", "outdated")
            }
        if (installed != null && missing.isEmpty()) {
            LaunchedEffect(installed) { queue.installed.remove(installed) }
        }
        val focused = queue.tasks.find { it.id == queue.focused }
        if (installed != null && missing.isNotEmpty()) {
            LauncherAlertDialog(
                onDismissRequest = { queue.installed.remove(installed) },
                title = { Text(ui.t("下载必需前置模组")) },
                text = {
                    Column {
                        missing.forEach { dep ->
                            Text(
                                listOf(
                                        dep.optString("title", dep.optString("name")),
                                        dep.optString("requiredVersion"),
                                    )
                                    .filter(String::isNotBlank)
                                    .joinToString(" · ")
                            )
                        }
                    }
                },
                confirmButton = {
                    StoreAction(
                        onClick = {
                            missing.forEach { dep -> enqueueDependency(queue, dep) }
                            queue.installed.remove(installed)
                        }
                    ) {
                        Text(ui.t("一键下载"))
                    }
                },
                dismissButton = {
                    StoreAction(onClick = { queue.installed.remove(installed) }) {
                        Text(ui.t("暂不下载"))
                    }
                },
            )
        } else if (focused != null) {
            StoreDialog(ui, ui.t("下载与安装"), { queue.focused = null }) {
                Text(ui.t("最小化后可在下载任务中查看进度。"), style = MaterialTheme.typography.bodySmall)
                Text(
                    ui.t(statusLabels.getValue(focused.status)),
                    style = MaterialTheme.typography.titleMedium,
                )
                StoreCard { Column(Modifier.padding(12.dp)) { TaskContents(ui, focused, true) } }
                StoreAction(
                    onClick = { queue.focused = null },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text(ui.t("最小化"))
                }
            }
        }
    }
}

private fun enqueueDependency(queue: StoreDownloads, dep: JSONObject) {
    val name = dep.optString("name")
    val args = params("appId" to 1281930, "expectedMod" to name)
    dep.optString("requiredVersion").takeIf(String::isNotBlank)?.let {
        args.put("minimumVersion", it)
    }
    queue.enqueue("workshop.download", args, dep.optString("title", name), "tModLoader 创意工坊")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StoreDownloadsPage(ui: LauncherUi) {
    val queue = LocalStoreDownloads.current
    var confirmClear by remember { mutableStateOf(false) }
    val tasks =
        queue.tasks.filter { it.status == "running" } +
            queue.tasks.filter { it.status == "queued" } +
            queue.tasks.asReversed().filter { !it.active }
    Surface(
        Modifier.fillMaxSize().launcherGlass(GlassRole.Panel, 24.dp),
        color =
            if (LocalLauncherSkin.current == "liquid")
                androidx.compose.ui.graphics.Color.Transparent
            else MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.large,
        border =
            if (LocalLauncherSkin.current == "liquid") null
            else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(340.dp),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        ui.t("下载任务"),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    if (tasks.any { !it.active })
                        StoreAction(onClick = { confirmClear = true }) { Text(ui.t("删除所有记录")) }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Text(ui.t("渲染器插件（ARM64）"), style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (name in listOf("GL4ES", "DXVK", "ANGLE", "MobileGL", "MobileGlues")) {
                            TextButton(onClick = {
                                ui.open("https://github.com/FireworkSky/tML-Pocket-Renderers/releases/latest/download/tml-${name.lowercase()}-arm64.apk")
                            }) { Text(name) }
                        }
                    }
                }
            }
            if (tasks.isEmpty())
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 150.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        StoreIcon(
                            "download",
                            Modifier.size(32.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            ui.t("还没有下载任务"),
                            Modifier.padding(vertical = 10.dp),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        StoreAction(onClick = { ui.navigate("versions") }) {
                            Text(ui.t("浏览下载资源") + "  →")
                        }
                    }
                }
            items(tasks, key = { it.id }) { task ->
                StoreCard { Column(Modifier.padding(16.dp)) { TaskContents(ui, task, false) } }
            }
        }
    }
    if (confirmClear) {
        LauncherAlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(ui.t("删除所有记录")) },
            text = { Text(ui.t("清除已完成、失败、已取消和已暂停的记录？已安装文件会保留，正在下载和排队的任务会继续。")) },
            confirmButton = {
                StoreAction(
                    onClick = {
                        queue.clearRecords()
                        confirmClear = false
                    }
                ) {
                    Text(ui.t("删除所有记录"))
                }
            },
            dismissButton = { StoreAction(onClick = { confirmClear = false }) { Text(ui.t("取消")) } },
        )
    }
}

private val statusLabels =
    mapOf(
        "queued" to "等待下载",
        "running" to "下载进行中",
        "paused" to "已暂停",
        "completed" to "安装完成",
        "failed" to "下载未完成",
        "cancelled" to "下载已取消",
    )

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskContents(ui: LauncherUi, task: StoreTask, compact: Boolean) {
    val queue = LocalStoreDownloads.current
    val scope = rememberCoroutineScope()
    val running = task.status == "running"
    val current =
        running && ui.state.optBoolean("busy") && ui.state.optString("operation") == task.method
    val percent = if (current) ui.state.optInt("progress", -1) else -1
    val message = if (current) ui.state.optString("message") else task.message
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 16.dp),
        ) {
            val iconSize = if (compact) 36.dp else 48.dp
            if (task.method == "workshop.download")
                Box(Modifier.size(iconSize), contentAlignment = Alignment.Center) {
                    StoreIcon(
                        if (task.args.optInt("appId") == 105600) "wallpaper" else "mod",
                        Modifier.size(28.dp),
                    )
                }
            else
                Image(
                    painterResource(
                        if (task.resumable) R.drawable.launcher_tmodloader
                        else R.drawable.launcher_terraria
                    ),
                    null,
                    Modifier.size(iconSize),
                )
            Column(Modifier.weight(1f)) {
                Text(
                    ui.t(task.source),
                    fontSize = 10.sp,
                    letterSpacing = 1.2.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(task.name, fontSize = if (compact) 16.sp else 20.sp)
                if (!compact)
                    Text(
                        ui.t(statusLabels.getValue(task.status)),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
            }
            if (percent >= 0) Text("$percent%", fontSize = if (compact) 18.sp else 22.sp)
        }
        if (task.downloadedBytes > 0)
            Text(
                "%.2f MB".format(task.downloadedBytes / 1_000_000.0),
                style = MaterialTheme.typography.bodySmall,
            )
        if (running) {
            if (percent >= 0)
                LinearProgressIndicator(
                    progress = { percent.coerceIn(0, 100) / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (message.isNotBlank())
            Text(
                ui.t(message),
                color =
                    if (task.status == "failed") MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        val canCancel =
            task.status == "queued" ||
                running && (!task.resumable || ui.state.optBoolean("downloadCanPause"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (canCancel)
                StoreAction(
                    onClick = { scope.launch { queue.cancel(task) } },
                    enabled = queue.cancelling != task.id,
                ) {
                    Text(ui.t(if (task.resumable) "暂停" else "取消任务"))
                }
            if (!task.active) {
                StoreAction(onClick = { queue.remove(task) }) { Text(ui.t("删除记录")) }
                if (task.status == "completed") {
                    StoreAction(
                        onClick = {
                            queue.focused = null
                            ui.navigate(
                                when {
                                    task.method == "download" -> "versions"
                                    task.method != "workshop.download" -> "games"
                                    task.args.optInt("appId") == 105600 -> "textures"
                                    else -> "mods"
                                }
                            )
                        }
                    ) {
                        Text(ui.t("查看已安装资源"))
                    }
                } else {
                    StoreAction(onClick = { queue.retry(task) }) {
                        Text(ui.t(if (task.resumable) "继续下载" else "重新下载"))
                    }
                    if (task.method == "store.steam.download")
                        StoreAction(
                            onClick = {
                                queue.focused = null
                                ui.navigate("steam")
                            }
                        ) {
                            Text(ui.t("管理 Steam 连接"))
                        }
                }
            }
            if (!compact)
                StoreAction(onClick = { queue.focused = task.id }) { Text(ui.t("查看下载窗口")) }
        }
        val mod =
            ui.state.optJSONArray("mods").objects().find {
                task.modId.isNotEmpty() &&
                    it.optString("id") == task.modId &&
                    task.instance == ui.state.optString("activeInstance")
            }
        if (mod != null) {
            var expanded by remember(task.id) { mutableStateOf(false) }
            StoreAction(onClick = { expanded = !expanded }) { Text(ui.t("查看模组依赖")) }
            if (expanded) {
                val deps = mod.optJSONArray("dependencies").objects()
                if (deps.isEmpty()) Text(ui.t("没有声明依赖。"))
                deps.forEach { dep ->
                    val state = dep.optString("status")
                    Text(
                        listOf(
                                dep.optString("title", dep.optString("name")),
                                ui.t(if (dep.optBoolean("optional")) "可选" else "必需"),
                                ui.t(
                                    mapOf(
                                        "missing" to "缺失",
                                        "outdated" to "版本不足",
                                        "disabled" to "未启用",
                                        "enabled" to "已启用",
                                    )[state] ?: state
                                ),
                                dep.optString("requiredVersion"),
                            )
                            .filter(String::isNotBlank)
                            .joinToString(" · ")
                    )
                    if (state in setOf("missing", "outdated"))
                        StoreAction(onClick = { enqueueDependency(queue, dep) }) {
                            Text(ui.t("下载"))
                        }
                }
            }
        }
    }
}
