package app.com.tmlpocket.feature.launcher.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun SteamCloudImportSheet(
    ui: LauncherUi,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    val skin = LocalLauncherSkin.current
    val btnShape = if (skin == "liquid") RoundedCornerShape(999.dp) else shape
    val scope = rememberCoroutineScope()
    val queue = LocalStoreDownloads.current
    val gameRunning = ui.state.optBoolean("gameRunning")

    var activeTab by rememberSaveable { mutableStateOf("worlds") } // "worlds" | "players" | "mods"
    var loading by remember { mutableStateOf(true) }
    var importing by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf("") }
    var resultMsg by remember { mutableStateOf("") }

    var worlds by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var players by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var subscribedMods by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var diagnostics by remember { mutableStateOf<List<String>>(emptyList()) }

    val installedModIds = remember(ui.state) {
        ui.state.optJSONArray("mods").objects()
            .mapTo(mutableSetOf()) { it.optString("id").lowercase(Locale.ROOT) }
    }

    val selectedCloudKeys = remember { mutableStateMapOf<String, JSONObject>() }
    val selectedModIds = remember { mutableStateMapOf<String, JSONObject>() }

    fun cloudKey(item: JSONObject) = "${item.optInt("appId")}:${item.optString("filename")}"

    fun loadCloud() {
        scope.launch {
            loading = true
            errorMsg = ""
            diagnostics = emptyList()
            try {
                val data = ui.request("steam.cloud.list", JSONObject()) as JSONObject
                worlds = data.optJSONArray("worlds").objects()
                players = data.optJSONArray("players").objects()
                subscribedMods = data.optJSONArray("subscribedMods").objects()
                diagnostics = data.optJSONArray("diagnostics").storeStrings()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMsg = e.message ?: ui.t("读取 Steam Cloud 列表失败")
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { loadCloud() }

    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    LauncherPopup(onClose, LauncherPopupKind.WideModal) {
        Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(ui.t("Steam 云存档与订阅导入"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        ui.t("单向导入（Steam Cloud → 本机）。覆盖同名文件前将自动创建本地备份。"),
                        fontSize = 11.sp,
                        color = colors.onSurfaceVariant,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { loadCloud() }, enabled = !loading && !importing) { Text(ui.t("刷新"), fontSize = 12.sp) }
                    PackButton("×", accessibility = ui.t("关闭"), click = onClose)
                }
            }

            if (gameRunning) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.errorContainer, shape)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        ui.t("游戏正在运行：请先关闭游戏再导入云端世界或角色（订阅模组仍可加入下载队列）。"),
                        fontSize = 12.sp,
                        color = colors.onErrorContainer,
                    )
                }
            }

            // Tab Strip
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CloudTabPill("${ui.t("世界")} (${worlds.size})", activeTab == "worlds", btnShape) { activeTab = "worlds" }
                CloudTabPill("${ui.t("角色")} (${players.size})", activeTab == "players", btnShape) { activeTab = "players" }
                CloudTabPill("${ui.t("订阅模组")} (${subscribedMods.size})", activeTab == "mods", btnShape) { activeTab = "mods" }
            }

            HorizontalDivider(color = colors.outline)

            if (resultMsg.isNotEmpty()) {
                Text(resultMsg, fontSize = 12.sp, color = colors.primary, fontWeight = FontWeight.Medium)
            }
            if (errorMsg.isNotEmpty()) {
                Text(errorMsg, fontSize = 12.sp, color = colors.error)
            }
            if (diagnostics.isNotEmpty()) {
                Text(
                    diagnostics.joinToString(" · "),
                    fontSize = 11.sp,
                    color = colors.error,
                )
            }

            when {
                loading -> {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp)
                            Text(ui.t("正在读取 Steam Cloud 与订阅列表…"), fontSize = 12.sp, color = colors.onSurfaceVariant)
                        }
                    }
                }
                activeTab == "mods" -> {
                    if (subscribedMods.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(ui.t("未找到已订阅的 tModLoader 创意工坊模组。"), fontSize = 13.sp, color = colors.onSurfaceVariant)
                        }
                    } else {
                        Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            subscribedMods.forEach { mod ->
                                val id = mod.optString("id")
                                val title = stripTerrariaAndBbCode(mod.optString("title")).ifBlank { id }
                                val internalName = mod.optJSONObject("keyValues")?.optString("name").orEmpty()
                                val alreadyInstalled = internalName.isNotBlank() && internalName.lowercase(Locale.ROOT) in installedModIds
                                val previewUrl = mod.optString("previewUrl").ifBlank { mod.optString("bannerUrl") }
                                val checked = selectedModIds.containsKey(id)
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(shape)
                                        .background(if (checked) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.38f))
                                        .border(1.dp, if (checked) colors.primary else colors.outline, shape)
                                        .clickable {
                                            if (checked) selectedModIds.remove(id) else selectedModIds[id] = mod
                                        }
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { if (it) selectedModIds[id] = mod else selectedModIds.remove(id) },
                                    )
                                    if (previewUrl.isNotBlank()) {
                                        Box(
                                            Modifier
                                                .size(34.dp)
                                                .clip(shape)
                                                .background(colors.surface)
                                                .border(1.dp, colors.outline, shape),
                                        ) {
                                            StoreImage(previewUrl, null, Modifier.fillMaxSize())
                                        }
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                            if (alreadyInstalled) SettingsBadge("✓ ${ui.t("已安装")}")
                                        }
                                        val size = mod.optLong("fileSize")
                                        val author = mod.optString("author")
                                        Text(
                                            listOf(author, "ID $id", if (size > 0) librarySize(size) else "")
                                                .filter(String::isNotBlank)
                                                .joinToString(" · "),
                                            fontSize = 11.sp,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    val list = if (activeTab == "worlds") worlds else players
                    if (list.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(
                                ui.t(if (activeTab == "worlds") "Steam Cloud 中未找到世界文件（.wld / .twld）。" else "Steam Cloud 中未找到角色文件（.plr / .tplr）。"),
                                fontSize = 13.sp,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    } else {
                        Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            list.forEach { file ->
                                val key = cloudKey(file)
                                val checked = selectedCloudKeys.containsKey(key)
                                val leaf = File(file.optString("filename").replace('\\', '/')).name
                                val ts = file.optLong("timestamp")
                                val dateStr = if (ts > 0) dateFmt.format(Date(ts * 1000L)) else ""
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(shape)
                                        .background(if (checked) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.38f))
                                        .border(1.dp, if (checked) colors.primary else colors.outline, shape)
                                        .clickable {
                                            if (checked) selectedCloudKeys.remove(key) else selectedCloudKeys[key] = file
                                        }
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { if (it) selectedCloudKeys[key] = file else selectedCloudKeys.remove(key) },
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(leaf, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                            SettingsBadge(file.optString("appName", "Terraria"))
                                        }
                                        Text(
                                            listOf(librarySize(file.optLong("fileSize")), dateStr).filter(String::isNotBlank).joinToString(" · "),
                                            fontSize = 11.sp,
                                            color = colors.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.outline)

            // Footer actions
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (activeTab == "mods") {
                    val uninstalledMods = subscribedMods.filter { mod ->
                        val internalName = mod.optJSONObject("keyValues")?.optString("name").orEmpty()
                        internalName.isBlank() || internalName.lowercase(Locale.ROOT) !in installedModIds
                    }
                    val targetBatch = if (uninstalledMods.isNotEmpty()) uninstalledMods else subscribedMods
                    val allSelected = targetBatch.isNotEmpty() && targetBatch.all { selectedModIds.containsKey(it.optString("id")) }
                    TextButton(
                        onClick = {
                            if (allSelected) selectedModIds.clear()
                            else targetBatch.forEach { selectedModIds[it.optString("id")] = it }
                        },
                        enabled = subscribedMods.isNotEmpty(),
                    ) {
                        Text(ui.t(if (allSelected) "取消全选" else "全选模组"), fontSize = 12.sp)
                    }
                    LauncherButton(
                        onClick = {
                            val chosen = selectedModIds.values.toList()
                            chosen.forEach { mod ->
                                val id = mod.optString("id")
                                val title = stripTerrariaAndBbCode(mod.optString("title")).ifBlank { id }
                                queue.enqueue(
                                    "workshop.download",
                                    params("appId" to 1281930, "id" to id, "title" to title),
                                    title,
                                    "tModLoader 创意工坊",
                                )
                            }
                            selectedModIds.clear()
                            resultMsg = ui.t("已将 {count} 个订阅模组加入下载队列。").replace("{count}", chosen.size.toString())
                            ui.notify(resultMsg)
                        },
                        enabled = selectedModIds.isNotEmpty(),
                    ) {
                        Text("${ui.t("加入下载队列")} (${selectedModIds.size})", fontSize = 12.sp)
                    }
                } else {
                    val currentList = if (activeTab == "worlds") worlds else players
                    TextButton(
                        onClick = {
                            val allSelected = currentList.isNotEmpty() && currentList.all { selectedCloudKeys.containsKey(cloudKey(it)) }
                            if (allSelected) currentList.forEach { selectedCloudKeys.remove(cloudKey(it)) }
                            else currentList.forEach { selectedCloudKeys[cloudKey(it)] = it }
                        },
                        enabled = currentList.isNotEmpty() && !importing,
                    ) {
                        Text(ui.t("全选当前列表"), fontSize = 12.sp)
                    }
                    LauncherButton(
                        onClick = {
                            val filesArr = JSONArray()
                            selectedCloudKeys.values.forEach { filesArr.put(it) }
                            scope.launch {
                                importing = true
                                errorMsg = ""
                                resultMsg = ""
                                try {
                                    val res = ui.request("steam.cloud.import", params("files" to filesArr)) as JSONObject
                                    val imported = res.optInt("imported")
                                    val backedUp = res.optInt("backedUp")
                                    val errs = res.optJSONArray("errors").storeStrings()
                                    selectedCloudKeys.clear()
                                    if (errs.isNotEmpty()) errorMsg = errs.joinToString("\n")
                                    if (imported > 0 || errs.isEmpty()) {
                                        resultMsg = ui.t("已导入 {count} 个云存档（自动备份 {backup} 个原有文件）。")
                                            .replace("{count}", imported.toString())
                                            .replace("{backup}", backedUp.toString())
                                        ui.notify(resultMsg)
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    errorMsg = e.message ?: ui.t("云存档导入失败")
                                } finally {
                                    importing = false
                                }
                            }
                        },
                        enabled = selectedCloudKeys.isNotEmpty() && !importing && !gameRunning,
                    ) {
                        Text(
                            if (importing) ui.t("正在导入…") else "${ui.t("导入所选存档")} (${selectedCloudKeys.size})",
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CloudTabPill(
    label: String,
    active: Boolean,
    shape: androidx.compose.ui.graphics.Shape,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Text(
        label,
        Modifier
            .clip(shape)
            .background(if (active) colors.primaryContainer else colors.surface)
            .border(1.dp, if (active) colors.primary else colors.outline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        color = if (active) colors.primary else colors.onSurface,
    )
}
