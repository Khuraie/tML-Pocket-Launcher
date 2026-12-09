package app.com.tmlpocket.feature.launcher.ui

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.com.tmlpocket.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private val terrariaColor = Regex("""\[c/[0-9a-fA-F]{6}:([^\]]*)]""")
private fun JSONObject.modTitle() = terrariaColor.replace(optString("title")) { it.groupValues[1] }
private fun JSONObject.updateTarget(modId: String, title: String) = params(
    "appId" to 1281930, "id" to getString("id"), "expectedMod" to modId,
    "expectedVersion" to getString("version"), "title" to title,
)

@Composable
internal fun LibraryThumbnail(data: String, placeholder: @Composable () -> Unit = {}) {
    if (!data.startsWith("data:image/")) return
    val image by produceState<ImageBitmap?>(null, data) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val bytes = Base64.decode(data.substringAfter(','), Base64.DEFAULT)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 256) sample *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
            }.getOrNull()
        }
    }
    val liquid = LocalLauncherSkin.current == "liquid"
    if (image == null) placeholder()
    image?.let {
        Image(
            it,
            null,
            Modifier.size(44.dp).then(if (liquid) Modifier.clip(GlassSquircleShape(12.dp)) else Modifier),
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
internal fun LibraryMods(ui: LauncherUi) {
    val entries = ui.state.optJSONArray("mods")
    val mods = remember(entries) { entries.objects() }
    val ready = !ui.state.optBoolean("busy")
    val manageable = remember(mods) { mods.filter { !it.optBoolean("builtin") && it.libraryString("error").isEmpty() } }
    val loader = ui.state.libraryString("tml")
    val candidates = remember(manageable, loader) {
        manageable.filter { it.libraryString("version").isNotBlank() }.map {
            params("id" to it.getString("id"), "version" to it.optString("version"),
                "loader" to loader.ifEmpty { it.libraryString("loaderVersion") }, "changed" to it.optLong("changed"), "size" to it.optLong("size"))
        }
    }
    val candidateKey = remember(candidates) { JSONArray(candidates).toString() }
    val instance = ui.state.optString("activeInstance")
    val queue = LocalStoreDownloads.current
    var refresh by remember(instance) { mutableIntStateOf(0) }
    var matches by remember(instance, candidateKey, refresh) { mutableStateOf<Map<String, JSONObject?>>(emptyMap()) }
    val icons = remember(instance, candidateKey) { mutableStateMapOf<String, String>() }
    var checking by remember(instance, candidateKey, refresh) { mutableStateOf(candidates.isNotEmpty()) }
    val updates = remember(matches, mods) {
        mods.mapNotNull { mod ->
            val id = mod.getString("id")
            val match = matches[id]?.takeIf { it.optBoolean("update") } ?: return@mapNotNull null
            val title = mod.modTitle().ifBlank { id }
            title to match.updateTarget(id, title)
        }.distinctBy { it.second.getString("expectedMod") }
    }
    val pendingUpdates = updates.filter { queue.matching("workshop.download", it.second) == null }
    var confirmUpdates by remember(instance, candidateKey, refresh) { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("all") }
    var sort by rememberSaveable { mutableStateOf("name") }
    var viewMode by rememberSaveable { mutableStateOf("cards") } // "cards" | "compact"
    var required by remember { mutableStateOf<JSONObject?>(null) }
    var pendingBulkEnabled by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var detailTarget by remember { mutableStateOf<ModDetailTarget?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(instance, candidateKey, refresh) {
        if (candidates.isEmpty()) return@LaunchedEffect
        try {
            val results = mutableMapOf<String, JSONObject?>()
            candidates.chunked(8).forEach { batch ->
                val found = ui.request("workshop.checkMods", params("mods" to JSONArray(batch))) as JSONObject
                batch.forEach { val id = it.getString("id"); results[id] = found.optJSONObject(id) }
            }
            matches = results
            val count = matches.values.count { it?.optBoolean("update") == true }
            if (refresh > 0 || count > 0) ui.notify(ui.t("检查完成：{updates} 个可更新，{unknown} 个无法确认。")
                .replace("{updates}", count.toString()).replace("{unknown}", matches.values.count { it == null }.toString()))
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { if (refresh > 0) ui.notify(ui.t(e.localizedMessage.orEmpty())) }
        finally { checking = false }
    }
    LaunchedEffect(instance, candidateKey) {
        for (batch in mods.filter { it.libraryString("error").isEmpty() }.chunked(24)) {
            try {
                val found = ui.request("mods.icons", params("ids" to JSONArray(batch.map { it.getString("id") }))) as JSONObject
                found.keys().forEach { icons[it] = found.getString(it) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Icons are optional. */ }
        }
    }
    fun enable(ids: List<String>, enabled: Boolean) {
        scope.launch { ui.libraryCall {
            val result = ui.request("mods.enable", params("ids" to JSONArray(ids), "enabled" to enabled))
            required = (result as? JSONObject)?.optJSONObject("missingDependencies")
        } }
    }
    val sorted by produceState<List<JSONObject>>(emptyList(), mods, matches, Triple(query, filter, sort)) {
        value = withContext(Dispatchers.Default) {
            mods.filter { mod ->
                val id = mod.optString("id")
                val text = listOf(mod.modTitle(), mod.optString("author"), id).joinToString(" ")
                val matchesFilter = when (filter) {
                    "on" -> mod.optBoolean("enabled")
                    "off" -> !mod.optBoolean("enabled")
                    "updates" -> matches[id]?.optBoolean("update") == true
                    else -> true
                }
                matchesFilter && text.contains(query.trim(), true)
            }.sortedWith(compareByDescending<JSONObject> {
                when (sort) {
                    "size" -> it.optLong("size")
                    "enabled" -> if (it.optBoolean("enabled")) 1L else 0L
                    "updated" -> it.optLong("changed")
                    else -> 0L
                }
            }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.modTitle() })
        }
    }

    val topInset = LocalLiquidTopInset.current
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    val skin = LocalLauncherSkin.current
    val btnShape = if (skin == "liquid") RoundedCornerShape(999.dp) else shape

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = when {
            maxWidth < 520.dp -> 1
            viewMode == "compact" -> 2
            maxWidth >= 900.dp -> 3
            else -> 2
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = topInset + 4.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LibraryModToolbar(
                        ui = ui,
                        query = query,
                        change = { query = it },
                        filter = filter,
                        setFilter = { filter = it },
                        sort = sort,
                        setSort = { sort = it },
                        updateLabel = when {
                            checking -> "正在检查"
                            pendingUpdates.isNotEmpty() -> "一键更新"
                            updates.isNotEmpty() -> "更新中"
                            else -> "检查更新"
                        },
                        canUpdate = !checking && candidates.isNotEmpty() && (updates.isEmpty() || pendingUpdates.isNotEmpty()),
                        update = { if (pendingUpdates.isNotEmpty()) confirmUpdates = true else if (updates.isEmpty()) refresh++ },
                        canManage = ready && manageable.isNotEmpty(),
                        manage = { pendingBulkEnabled = it },
                        viewMode = viewMode,
                        onToggleViewMode = { viewMode = if (viewMode == "cards") "compact" else "cards" },
                    )
                    if (sorted.isEmpty() && (mods.isEmpty() || filter != "all" || query.isNotBlank())) {
                        LibraryEmptyMods(ui, mods.isNotEmpty()) { query = ""; filter = "all" }
                    }
                }
            }
            itemsIndexed(sorted, key = { index, mod -> mod.getString("id") + ":" + index }) { _, mod ->
                val id = mod.getString("id")
                val title = mod.modTitle().ifBlank { id }
                val author = mod.libraryString("author").ifEmpty { id }
                val version = mod.libraryString("version")
                val error = mod.libraryString("error")
                val builtin = mod.optBoolean("builtin")
                val enabled = mod.optBoolean("enabled")
                val match = matches[id]
                val hasUpdate = match?.optBoolean("update") == true
                val workshopId = match?.optString("id").orEmpty()
                val iconData = icons[id].orEmpty()
                val sizeStr = librarySize(mod.optLong("size"))

                fun openSheet(tab: String) {
                    detailTarget = ModDetailTarget(
                        appId = 1281930,
                        workshopId = workshopId,
                        localMod = mod,
                        localIconData = iconData,
                        updateMatch = match,
                        initialTab = tab,
                    )
                }

                if (viewMode == "compact") {
                    // Compact density row for 30-60+ mod lists (NO Delete button on card)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .alpha(if (enabled || builtin) 1f else 0.72f)
                            .background(colors.surface)
                            .border(1.dp, if (enabled) colors.primary else colors.outline, shape)
                            .clickable { openSheet("overview") }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            Modifier
                                .width(3.dp)
                                .height(36.dp)
                                .background(if (enabled) colors.primary else colors.outline, shape),
                        )
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(shape)
                                .background(colors.surfaceVariant)
                                .border(1.dp, if (enabled) colors.primary else colors.outline, shape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (iconData.isBlank()) Icon(painterResource(R.drawable.launcher_mod), null, Modifier.size(22.dp), tint = colors.primary)
                            else LibraryThumbnail(iconData)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                if (hasUpdate) {
                                    Text(
                                        "↑ ${match!!.optString("version")}",
                                        Modifier.background(colors.primary, shape).padding(horizontal = 5.dp, vertical = 1.dp),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.onPrimary,
                                    )
                                }
                            }
                            Text(
                                listOf(author, version, sizeStr).filter(String::isNotBlank).joinToString(" · "),
                                fontSize = 11.sp,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (!builtin && error.isEmpty()) {
                            Text(
                                "⚙",
                                Modifier
                                    .clip(btnShape)
                                    .background(colors.surfaceVariant.copy(alpha = 0.5f))
                                    .border(1.dp, colors.outline, btnShape)
                                    .clickable { openSheet("config") }
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                fontSize = 12.sp,
                            )
                            Switch(
                                checked = enabled,
                                onCheckedChange = { enable(listOf(id), it) },
                                enabled = ready,
                            )
                        }
                    }
                } else {
                    // Rich Adaptive Manage Card (Atmospheric header + live dot + Config/Details/Update dock + NO Delete button)
                    val cardBg = if (skin == "liquid") colors.surface.copy(alpha = 0.72f) else colors.surface
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .alpha(if (enabled || builtin) 1f else 0.78f)
                            .background(cardBg)
                            .border(1.dp, if (enabled) colors.primary else colors.outline, shape)
                            .clickable { openSheet("overview") },
                    ) {
                        // Atmospheric Tinted Header
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            colors.primaryContainer.copy(alpha = if (enabled) 0.85f else 0.35f),
                                            colors.surface.copy(alpha = 0.92f),
                                        ),
                                    ),
                                )
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(Modifier.size(44.dp)) {
                                    Box(
                                        Modifier
                                            .fillMaxSize()
                                            .clip(shape)
                                            .background(colors.background.copy(alpha = 0.5f))
                                            .border(1.5.dp, if (enabled) colors.primary else colors.outline, shape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (iconData.isBlank()) Icon(painterResource(R.drawable.launcher_mod), null, Modifier.size(24.dp), tint = colors.primary)
                                        else LibraryThumbnail(iconData)
                                    }
                                    // Live enabled status dot
                                    Box(
                                        Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(if (enabled || builtin) Color(0xFF4ADE80) else Color(0xFF64748B))
                                            .border(1.5.dp, colors.background, CircleShape),
                                    )
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(author, fontSize = 11.sp, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        val side = mod.libraryString("side").ifBlank { if (builtin) ui.t("内置") else "Mod" }
                                        Text(
                                            side,
                                            Modifier.background(colors.background.copy(alpha = 0.45f), shape).padding(horizontal = 5.dp, vertical = 1.dp),
                                            fontSize = 10.sp,
                                            color = colors.onSurface,
                                        )
                                        Text(
                                            listOf(version, sizeStr).filter(String::isNotBlank).joinToString(" · "),
                                            Modifier.background(colors.background.copy(alpha = 0.35f), shape).padding(horizontal = 5.dp, vertical = 1.dp),
                                            fontSize = 10.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (!builtin && error.isEmpty()) {
                                    Switch(
                                        checked = enabled,
                                        onCheckedChange = { enable(listOf(id), it) },
                                        enabled = ready,
                                    )
                                }
                            }
                        }

                        if (error.isNotBlank()) {
                            Text(
                                ui.t(error),
                                Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                fontSize = 11.sp,
                                color = colors.error,
                            )
                        }

                        HorizontalDivider(color = colors.outline.copy(alpha = 0.5f))

                        // Bottom Quick Dock: Config · Details/Comments · Inline Update (NO Delete button!)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (!builtin && error.isEmpty()) {
                                    Text(
                                        "⚙ ${ui.t("配置")}",
                                        Modifier
                                            .clip(btnShape)
                                            .background(colors.surfaceVariant.copy(alpha = 0.45f))
                                            .border(1.dp, colors.outline, btnShape)
                                            .clickable { openSheet("config") }
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                                Text(
                                    if (workshopId.isNotBlank()) "${ui.t("详情")} · 💬" else ui.t("详情"),
                                    Modifier
                                        .clip(btnShape)
                                        .background(colors.surfaceVariant.copy(alpha = 0.45f))
                                        .border(1.dp, colors.outline, btnShape)
                                        .clickable { openSheet("overview") }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            if (hasUpdate) {
                                Text(
                                    "↑ ${match!!.optString("version")}",
                                    Modifier
                                        .clip(btnShape)
                                        .background(colors.primary)
                                        .clickable {
                                            val upd = match.updateTarget(id, title)
                                            queue.enqueue("workshop.download", upd, title, "tModLoader 创意工坊")
                                            ui.notify("${ui.t("已加入更新队列")}：$title")
                                        }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onPrimary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Shared Adaptive Mod Detail Sheet (with Overview, Comments, Change Notes, Config & safe 2-tap Delete)
    detailTarget?.let { activeTarget ->
        val freshLocal = mods.find { it.optString("id") == activeTarget.localMod?.optString("id") } ?: activeTarget.localMod
        ModDetailSheet(
            ui = ui,
            target = activeTarget.copy(localMod = freshLocal),
            onToggleEnabled = { modId, next -> enable(listOf(modId), next) },
            onDeleted = { detailTarget = null },
            onClose = { detailTarget = null },
        )
    }

    if (confirmUpdates && pendingUpdates.isNotEmpty()) {
        LauncherAlertDialog(onDismissRequest = { confirmUpdates = false },
            title = { Text(ui.t("更新全部模组？")) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(ui.t("将下载并安装以下 {count} 个模组的兼容更新。").replace("{count}", pendingUpdates.size.toString()))
                pendingUpdates.forEach { (title, target) -> Text("$title · ${target.getString("expectedVersion")}") }
            } },
            confirmButton = { Button(onClick = {
                if (confirmUpdates && instance == ui.state.optString("activeInstance")) {
                    confirmUpdates = false
                    queue.enqueueModUpdates(pendingUpdates)
                }
            }) { Text(ui.t("确认更新")) } },
            dismissButton = { TextButton(onClick = { confirmUpdates = false }) { Text(ui.t("取消")) } })
    }
    pendingBulkEnabled?.let { enabled ->
        LauncherAlertDialog(onDismissRequest = { pendingBulkEnabled = null },
            title = { Text(ui.t(if (enabled) "全部启用？" else "全部停用？")) },
            text = { Text(ui.t("作用于全部可管理模组。停用时会联动停用依赖项，下次启动生效。")) },
            confirmButton = {
                Button(enabled = ready && manageable.isNotEmpty(), onClick = {
                    pendingBulkEnabled = null
                    enable(manageable.map { it.getString("id") }, enabled)
                }) { Text(ui.t(if (enabled) "全部启用" else "全部停用")) }
            },
            dismissButton = { TextButton(onClick = { pendingBulkEnabled = null }) { Text(ui.t("取消")) } })
    }
    required?.let { missing ->
        LauncherAlertDialog(onDismissRequest = { required = null }, title = { Text(ui.t("缺少必需模组")) },
            text = { Column {
                Text(ui.t("下载以下依赖后，再次启用模组。"))
                missing.keys().forEach { name -> LibraryDependency(ui, params("name" to name, "title" to name,
                    "requiredVersion" to missing.optString(name), "status" to "missing")) }
            } }, confirmButton = { TextButton(onClick = { required = null }) { Text(ui.t("关闭")) } })
    }
}

@Composable
private fun LibraryDependency(ui: LauncherUi, dependency: JSONObject) {
    val name = dependency.getString("name")
    val title = dependency.optString("title", name)
    val required = dependency.libraryString("requiredVersion")
    val status = dependency.optString("status")
    val installed = dependency.libraryString("installedVersion")
    val statusLabel = when (status) {
        "missing" -> "缺失"
        "outdated" -> "版本不足"
        "enabled" -> "已启用"
        else -> "未启用"
    }
    Text(listOf(title, ui.t(if (dependency.optBoolean("optional")) "可选" else "必需"), ui.t(statusLabel),
        if (required.isEmpty()) "" else ui.t("至少 {version}").replace("{version}", required),
        if (installed.isEmpty()) "" else ui.t("已安装 {version}").replace("{version}", installed)).filter(String::isNotBlank).joinToString(" · "))
    if (status == "missing" || status == "outdated") {
        val target = params("appId" to 1281930, "expectedMod" to name)
        if (required.isNotEmpty()) target.put("minimumVersion", required)
        StoreWorkshopDownload(ui, target, title)
    }
}
