package app.com.tmlpocket.feature.launcher.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private fun humanizeConfigKey(key: String): String =
    key.replace(Regex("([a-z])([A-Z])"), "$1 $2")
        .replace('_', ' ')
        .trim()
        .ifEmpty { key }

@Composable
internal fun ModConfigEditorTab(
    ui: LauncherUi,
    modId: String,
    modTitle: String,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    val skin = LocalLauncherSkin.current
    val btnShape = if (skin == "liquid") RoundedCornerShape(999.dp) else shape
    val scope = rememberCoroutineScope()
    val gameRunning = ui.state.optBoolean("gameRunning")

    var loading by remember(modId) { mutableStateOf(true) }
    var saving by remember(modId) { mutableStateOf(false) }
    var configFiles by remember(modId) { mutableStateOf<List<JSONObject>>(emptyList()) }
    var activeFileName by rememberSaveable(modId) { mutableStateOf("") }
    var rawJson by remember(modId, activeFileName) { mutableStateOf("") }
    var draftJson by remember(modId, activeFileName) { mutableStateOf<JSONObject?>(null) }
    var jsonRevision by remember(modId, activeFileName) { mutableIntStateOf(0) }
    var rawMode by rememberSaveable(modId) { mutableStateOf(false) }
    var dirty by remember(modId, activeFileName) { mutableStateOf(false) }
    var errorMsg by remember(modId, activeFileName) { mutableStateOf("") }
    var confirmReset by remember { mutableStateOf(false) }

    fun loadFile(fileName: String) {
        scope.launch {
            loading = true
            errorMsg = ""
            try {
                val res = ui.request("mods.configs.read", params("file" to fileName)) as JSONObject
                val content = res.optString("content")
                rawJson = content
                draftJson = runCatching { JSONObject(content) }.getOrNull()
                dirty = false
                jsonRevision++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMsg = e.message ?: ui.t("读取配置文件失败")
            } finally {
                loading = false
            }
        }
    }

    fun loadList() {
        scope.launch {
            loading = true
            errorMsg = ""
            try {
                val arr = ui.request("mods.configs.list", params("modId" to modId)) as JSONArray
                val list = arr.objects()
                configFiles = list
                val next = list.firstOrNull { it.optString("name") == activeFileName }?.optString("name")
                    ?: list.firstOrNull()?.optString("name").orEmpty()
                activeFileName = next
                if (next.isNotEmpty()) loadFile(next) else loading = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMsg = e.message ?: ui.t("读取配置列表失败")
                loading = false
            }
        }
    }

    LaunchedEffect(modId) { loadList() }

    fun mutateJson(action: (JSONObject) -> Unit) {
        val current = draftJson ?: return
        val copy = JSONObject(current.toString())
        action(copy)
        draftJson = copy
        rawJson = copy.toString(2)
        dirty = true
        jsonRevision++
    }

    fun saveConfig() {
        if (activeFileName.isEmpty() || gameRunning || saving) return
        val textToSave = if (rawMode) rawJson else (draftJson?.toString(2) ?: rawJson)
        val parsed = runCatching { JSONObject(textToSave) }.getOrElse { err ->
            errorMsg = "${ui.t("JSON 格式无效")}：${err.message}"
            return
        }
        scope.launch {
            saving = true
            errorMsg = ""
            try {
                val res = ui.request(
                    "mods.configs.save",
                    params("file" to activeFileName, "content" to parsed.toString(2)),
                ) as JSONObject
                rawJson = res.optString("content", parsed.toString(2))
                draftJson = runCatching { JSONObject(rawJson) }.getOrNull()
                dirty = false
                jsonRevision++
                ui.notify("${ui.t("已保存配置")} ($activeFileName)")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMsg = e.message ?: ui.t("保存配置失败")
            } finally {
                saving = false
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (gameRunning) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(colors.errorContainer, shape)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    ui.t("游戏正在运行：请先关闭游戏再修改模组配置，避免存档或配置冲突。"),
                    fontSize = 12.sp,
                    color = colors.onErrorContainer,
                )
            }
        }

        when {
            loading -> {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.5.dp)
                }
            }
            configFiles.isEmpty() -> {
                Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(ui.t("未找到此模组的配置文件"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            ui.t("tModLoader 会在首次加载「{mod}」时在 ModConfigs 目录自动生成 JSON 配置文件。请先启动一次游戏后再返回编辑。")
                                .replace("{mod}", modTitle.ifBlank { modId }),
                            fontSize = 12.sp,
                            color = colors.onSurfaceVariant,
                        )
                        TextButton(onClick = { loadList() }) { Text(ui.t("重新扫描")) }
                    }
                }
            }
            else -> {
                // Config file selector strip + mode/reset actions
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        configFiles.forEach { cfg ->
                            val name = cfg.optString("name")
                            val label = cfg.optString("configName", name)
                            val active = name == activeFileName
                            Text(
                                label,
                                Modifier
                                    .clip(btnShape)
                                    .background(if (active) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.4f))
                                    .border(1.dp, if (active) colors.primary else colors.outline, btnShape)
                                    .clickable {
                                        if (name != activeFileName) {
                                            activeFileName = name
                                            loadFile(name)
                                        }
                                    }
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) colors.primary else colors.onSurface,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = {
                                if (rawMode) {
                                    val parsed = runCatching { JSONObject(rawJson) }.getOrNull()
                                    if (parsed == null) {
                                        errorMsg = ui.t("当前 Raw JSON 有语法错误，请修正后再切回可视化视图")
                                    } else {
                                        draftJson = parsed
                                        errorMsg = ""
                                        rawMode = false
                                    }
                                } else {
                                    rawJson = draftJson?.toString(2) ?: rawJson
                                    rawMode = true
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(ui.t(if (rawMode) "可视化" else "Raw JSON"), fontSize = 11.sp)
                        }
                        TextButton(
                            onClick = { confirmReset = true },
                            enabled = !gameRunning && !saving,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(ui.t("重置默认"), fontSize = 11.sp, color = colors.error)
                        }
                    }
                }

                Text(
                    "ModConfigs/$activeFileName",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (errorMsg.isNotEmpty()) {
                    Text(errorMsg, fontSize = 12.sp, color = colors.error)
                }

                // Body: Visual fields or Raw JSON
                if (rawMode || draftJson == null) {
                    OutlinedTextField(
                        value = rawJson,
                        onValueChange = {
                            rawJson = it
                            dirty = true
                            errorMsg = ""
                        },
                        enabled = !gameRunning,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    )
                } else {
                    val rootObj = draftJson!!
                    key(jsonRevision) {
                        Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            JsonObjectFields(
                                ui = ui,
                                obj = rootObj,
                                enabled = !gameRunning,
                                depth = 0,
                                onUpdate = { key, newValue ->
                                    mutateJson { it.put(key, newValue) }
                                },
                            )
                        }
                    }
                }

                // Save footer
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        ui.t(if (dirty) "有未保存的更改（原子写入 + JSON 校验）" else "配置已是最新保存状态"),
                        fontSize = 11.sp,
                        color = if (dirty) colors.primary else colors.onSurfaceVariant,
                    )
                    LauncherButton(
                        onClick = ::saveConfig,
                        enabled = dirty && !gameRunning && !saving,
                    ) {
                        Text(ui.t(if (saving) "保存中…" else "保存配置"), fontSize = 12.sp)
                    }
                }
            }
        }
    }

    if (confirmReset) {
        LauncherAlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(ui.t("重置为默认配置？")) },
            text = {
                Text(
                    ui.t("将删除「{file}」，下次启动游戏时 tModLoader 会自动重建默认配置。")
                        .replace("{file}", activeFileName),
                    fontSize = 12.sp,
                )
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(ui.t("取消")) } },
            confirmButton = {
                LauncherButton(onClick = {
                    confirmReset = false
                    scope.launch {
                        saving = true
                        try {
                            ui.request("mods.configs.reset", params("file" to activeFileName))
                            ui.notify(ui.t("已重置为默认配置"))
                            loadList()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            errorMsg = e.message ?: ui.t("重置失败")
                        } finally {
                            saving = false
                        }
                    }
                }) { Text(ui.t("确认重置")) }
            },
        )
    }
}

@Composable
private fun JsonObjectFields(
    ui: LauncherUi,
    obj: JSONObject,
    enabled: Boolean,
    depth: Int,
    onUpdate: (String, Any) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    val keys = remember(obj.toString()) { obj.keys().asSequence().toList() }

    if (keys.isEmpty()) {
        Text(ui.t("此配置对象为空。"), fontSize = 12.sp, color = colors.onSurfaceVariant)
        return
    }

    keys.forEach { key ->
        val value = obj.opt(key)
        val label = humanizeConfigKey(key)
        when (value) {
            is Boolean -> {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceVariant.copy(alpha = 0.35f), shape)
                        .border(1.dp, colors.outline, shape)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        if (label != key) Text(key, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = colors.onSurfaceVariant)
                    }
                    Switch(
                        checked = value,
                        onCheckedChange = { onUpdate(key, it) },
                        enabled = enabled,
                    )
                }
            }
            is Number -> {
                val isInt = value is Int || value is Long
                var draft by remember(value) { mutableStateOf(value.toString()) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceVariant.copy(alpha = 0.35f), shape)
                        .border(1.dp, colors.outline, shape)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        if (label != key) Text(key, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = colors.onSurfaceVariant)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = {
                                if (isInt) {
                                    val next = value.toLong() - 1L
                                    draft = next.toString()
                                    onUpdate(key, next)
                                } else {
                                    val next = ((value.toDouble() - 0.1) * 100.0).toLong() / 100.0
                                    draft = next.toString()
                                    onUpdate(key, next)
                                }
                            },
                            enabled = enabled,
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(30.dp),
                        ) { Text("−", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { text ->
                                draft = text
                                if (isInt) text.trim().toLongOrNull()?.let { onUpdate(key, it) }
                                else text.trim().toDoubleOrNull()?.let { onUpdate(key, it) }
                            },
                            enabled = enabled,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            textStyle = LocalTextStyle.current.copy(fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                            modifier = Modifier.width(86.dp),
                        )
                        TextButton(
                            onClick = {
                                if (isInt) {
                                    val next = value.toLong() + 1L
                                    draft = next.toString()
                                    onUpdate(key, next)
                                } else {
                                    val next = ((value.toDouble() + 0.1) * 100.0).toLong() / 100.0
                                    draft = next.toString()
                                    onUpdate(key, next)
                                }
                            },
                            enabled = enabled,
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(30.dp),
                        ) { Text("+", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
            is String -> {
                var draft by remember(value) { mutableStateOf(value) }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceVariant.copy(alpha = 0.35f), shape)
                        .border(1.dp, colors.outline, shape)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    OutlinedTextField(
                        value = draft,
                        onValueChange = {
                            draft = it
                            onUpdate(key, it)
                        },
                        enabled = enabled,
                        singleLine = true,
                        textStyle = LocalTextStyle.current.copy(fontSize = 12.sp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            is JSONObject -> {
                var expanded by rememberSaveable(key, depth) { mutableStateOf(false) }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceVariant.copy(alpha = 0.28f), shape)
                        .border(1.dp, colors.outline, shape)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().clickable { expanded = !expanded },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${value.length()} ${ui.t("项")} ${if (expanded) "▴" else "▾"}",
                            fontSize = 11.sp,
                            color = colors.primary,
                        )
                    }
                    if (expanded && depth < 4) {
                        JsonObjectFields(ui, value, enabled, depth + 1) { childKey, childVal ->
                            val copy = JSONObject(value.toString())
                            copy.put(childKey, childVal)
                            onUpdate(key, copy)
                        }
                    }
                }
            }
            is JSONArray -> {
                var expanded by rememberSaveable(key, depth) { mutableStateOf(false) }
                var arrText by remember(value.toString()) { mutableStateOf(value.toString(2)) }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceVariant.copy(alpha = 0.28f), shape)
                        .border(1.dp, colors.outline, shape)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().clickable { expanded = !expanded },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "[${value.length()}] ${if (expanded) "▴" else "▾"}",
                            fontSize = 11.sp,
                            color = colors.primary,
                        )
                    }
                    if (expanded) {
                        OutlinedTextField(
                            value = arrText,
                            onValueChange = { text ->
                                arrText = text
                                runCatching { JSONArray(text) }.getOrNull()?.let { onUpdate(key, it) }
                            },
                            enabled = enabled,
                            textStyle = LocalTextStyle.current.copy(fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp, max = 160.dp),
                        )
                    }
                }
            }
            else -> {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceVariant.copy(alpha = 0.25f), shape)
                        .border(1.dp, colors.outline, shape)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(label, fontSize = 12.sp)
                    Text(value?.toString() ?: "null", fontSize = 12.sp, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}
