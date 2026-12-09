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
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private data class ConfigFieldModel(
    val key: String,
    val label: String,
    val tooltip: String,
    val header: String,
    val kind: String, // "bool" | "int" | "float" | "string" | "enum" | "object" | "array"
    val defaultValue: Any?,
    val reloadRequired: Boolean,
    val hasRange: Boolean,
    val min: Double,
    val max: Double,
    val step: Double,
    val enumValues: List<String>,
)

private data class ConfigTabModel(
    val className: String,
    val fileName: String,
    val displayName: String,
    val scope: String,
    val existsOnDisk: Boolean,
    val fromAssembly: Boolean,
    val fields: List<ConfigFieldModel>,
    val initialJson: String,
)

private fun parseConfigTabs(schema: JSONObject): List<ConfigTabModel> {
    val arr = schema.optJSONArray("configs") ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        val obj = arr.optJSONObject(i) ?: return@mapNotNull null
        val fieldsArr = obj.optJSONArray("fields")
        val fields = if (fieldsArr == null) emptyList() else (0 until fieldsArr.length()).mapNotNull { j ->
            val f = fieldsArr.optJSONObject(j) ?: return@mapNotNull null
            val hasRange = f.has("min") && f.has("max")
            ConfigFieldModel(
                key = f.optString("key"),
                label = f.optString("label").ifBlank { f.optString("key") },
                tooltip = f.optString("tooltip"),
                header = f.optString("header"),
                kind = f.optString("kind", "string"),
                defaultValue = if (f.isNull("defaultValue")) null else f.opt("defaultValue"),
                reloadRequired = f.optBoolean("reloadRequired"),
                hasRange = hasRange,
                min = f.optDouble("min", 0.0),
                max = f.optDouble("max", 100.0),
                step = f.optDouble("step", 0.0),
                enumValues = f.optJSONArray("enumValues").storeStrings(),
            )
        }
        ConfigTabModel(
            className = obj.optString("className"),
            fileName = obj.optString("fileName"),
            displayName = obj.optString("displayName").ifBlank { obj.optString("className") },
            scope = obj.optString("scope", "ClientSide"),
            existsOnDisk = obj.optBoolean("existsOnDisk"),
            fromAssembly = obj.optBoolean("fromAssembly"),
            fields = fields,
            initialJson = obj.optString("rawJson", "{}"),
        )
    }
}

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
    var configTabs by remember(modId) { mutableStateOf<List<ConfigTabModel>>(emptyList()) }
    var activeIndex by rememberSaveable(modId) { mutableIntStateOf(0) }
    var rawJson by remember(modId, activeIndex) { mutableStateOf("{}") }
    var draftJson by remember(modId, activeIndex) { mutableStateOf<JSONObject?>(null) }
    var jsonRevision by remember(modId, activeIndex) { mutableIntStateOf(0) }
    var rawMode by rememberSaveable(modId) { mutableStateOf(false) }
    var dirty by remember(modId, activeIndex) { mutableStateOf(false) }
    var errorMsg by remember(modId, activeIndex) { mutableStateOf("") }
    var confirmReset by remember { mutableStateOf(false) }

    fun selectTab(tabs: List<ConfigTabModel>, idx: Int) {
        if (tabs.isEmpty()) return
        val safe = idx.coerceIn(0, tabs.lastIndex)
        activeIndex = safe
        val tab = tabs[safe]
        rawJson = tab.initialJson
        draftJson = runCatching { JSONObject(tab.initialJson) }.getOrDefault(JSONObject())
        dirty = false
        errorMsg = ""
        jsonRevision++
    }

    fun loadSchema() {
        scope.launch {
            loading = true
            errorMsg = ""
            try {
                val schema = ui.request("mods.configs.schema", params("modId" to modId)) as JSONObject
                val tabs = parseConfigTabs(schema)
                configTabs = tabs
                selectTab(tabs, activeIndex)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMsg = e.message ?: ui.t("读取模组配置失败")
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(modId) { loadSchema() }

    val activeTab = configTabs.getOrNull(activeIndex)

    fun mutateJson(action: (JSONObject) -> Unit) {
        val current = draftJson ?: JSONObject()
        val copy = JSONObject(current.toString())
        action(copy)
        draftJson = copy
        rawJson = copy.toString(2)
        dirty = true
        jsonRevision++
    }

    fun saveConfig() {
        val tab = activeTab ?: return
        if (gameRunning || saving) return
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
                    params("file" to tab.fileName, "content" to parsed.toString(2)),
                ) as JSONObject
                rawJson = res.optString("content", parsed.toString(2))
                draftJson = runCatching { JSONObject(rawJson) }.getOrDefault(parsed)
                dirty = false
                jsonRevision++
                ui.notify("${ui.t("已保存配置")} (${tab.displayName})")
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
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.5.dp)
                        Text(ui.t("正在解析模组配置结构…"), fontSize = 12.sp, color = colors.onSurfaceVariant)
                    }
                }
            }
            configTabs.isEmpty() || activeTab == null -> {
                Box(Modifier.weight(1f).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(ui.t("此模组未提供可编辑的 ModConfig"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            ui.t("「{mod}」未在程序集或 ModConfigs 目录中声明配置项。")
                                .replace("{mod}", modTitle.ifBlank { modId }),
                            fontSize = 12.sp,
                            color = colors.onSurfaceVariant,
                        )
                        if (errorMsg.isNotEmpty()) Text(errorMsg, fontSize = 11.sp, color = colors.error)
                        TextButton(onClick = { loadSchema() }) { Text(ui.t("重新扫描")) }
                    }
                }
            }
            else -> {
                // Top Bar: Config selector tabs + scope badge + Raw JSON / Reset
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        configTabs.forEachIndexed { idx, tab ->
                            val active = idx == activeIndex
                            val scopeTag = if (tab.scope.equals("ServerSide", true)) ui.t("服务端") else ui.t("客户端")
                            Row(
                                Modifier
                                    .clip(btnShape)
                                    .background(if (active) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.4f))
                                    .border(1.dp, if (active) colors.primary else colors.outline, btnShape)
                                    .clickable { if (idx != activeIndex) selectTab(configTabs, idx) }
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    tab.displayName,
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (active) colors.primary else colors.onSurface,
                                    maxLines = 1,
                                )
                                Text(
                                    scopeTag,
                                    fontSize = 9.sp,
                                    color = colors.onSurfaceVariant,
                                )
                            }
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
                    "ModConfigs/${activeTab.fileName}" + if (!activeTab.existsOnDisk) " · ${ui.t("默认配置（保存后生成）")}" else "",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (errorMsg.isNotEmpty()) {
                    Text(errorMsg, fontSize = 12.sp, color = colors.error)
                }

                // Body: In-Game-Style Visual Config Editor OR Raw JSON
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
                    val currentObj = draftJson!!
                    key(activeIndex, jsonRevision) {
                        Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            if (activeTab.fields.isEmpty()) {
                                Text(ui.t("此配置类没有公开可编辑字段，可切换到 Raw JSON 查看。"), fontSize = 12.sp, color = colors.onSurfaceVariant)
                            } else {
                                activeTab.fields.forEach { field ->
                                    if (field.header.isNotBlank()) {
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(top = 6.dp, bottom = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            HorizontalDivider(Modifier.weight(0.15f), color = colors.primary.copy(alpha = 0.5f))
                                            Text(
                                                field.header,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = colors.primary,
                                            )
                                            HorizontalDivider(Modifier.weight(1f), color = colors.primary.copy(alpha = 0.5f))
                                        }
                                    }
                                    SchemaConfigFieldRow(
                                        ui = ui,
                                        field = field,
                                        currentValue = if (currentObj.has(field.key) && !currentObj.isNull(field.key)) {
                                            currentObj.opt(field.key)
                                        } else {
                                            field.defaultValue
                                        },
                                        enabled = !gameRunning,
                                        onUpdate = { nextVal -> mutateJson { it.put(field.key, nextVal) } },
                                    )
                                }
                            }
                        }
                    }
                }

                // Footer: status + Save button
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        ui.t(if (dirty) "有未保存的更改（原子写入 + JSON 校验）" else "配置已是最新状态"),
                        fontSize = 11.sp,
                        color = if (dirty) colors.primary else colors.onSurfaceVariant,
                    )
                    LauncherButton(
                        onClick = ::saveConfig,
                        enabled = (dirty || !activeTab.existsOnDisk) && !gameRunning && !saving,
                    ) {
                        Text(ui.t(if (saving) "保存中…" else "保存配置"), fontSize = 12.sp)
                    }
                }
            }
        }
    }

    if (confirmReset && activeTab != null) {
        LauncherAlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(ui.t("重置为默认配置？")) },
            text = {
                Text(
                    ui.t("将恢复「{file}」的所有选项为默认值。")
                        .replace("{file}", activeTab.displayName),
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
                            ui.request("mods.configs.reset", params("file" to activeTab.fileName))
                            ui.notify(ui.t("已重置为默认配置"))
                            loadSchema()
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
private fun SchemaConfigFieldRow(
    ui: LauncherUi,
    field: ConfigFieldModel,
    currentValue: Any?,
    enabled: Boolean,
    onUpdate: (Any) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.small
    val btnShape = if (LocalLauncherSkin.current == "liquid") RoundedCornerShape(999.dp) else shape

    val headerLabel: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(field.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                if (field.reloadRequired) {
                    Text(
                        ui.t("需重载"),
                        Modifier.background(colors.primaryContainer, shape).padding(horizontal = 5.dp, vertical = 1.dp),
                        fontSize = 9.sp,
                        color = colors.primary,
                    )
                }
            }
            if (field.tooltip.isNotBlank()) {
                Text(
                    field.tooltip,
                    fontSize = 11.sp,
                    color = colors.onSurfaceVariant,
                    lineHeight = 15.sp,
                )
            }
        }
    }

    when (field.kind) {
        "bool" -> {
            val checked = (currentValue as? Boolean) ?: (field.defaultValue as? Boolean) ?: false
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceVariant.copy(alpha = 0.35f), shape)
                    .border(1.dp, colors.outline, shape)
                    .clickable(enabled = enabled) { onUpdate(!checked) }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f).padding(end = 10.dp)) { headerLabel() }
                CompactModToggle(checked = checked, enabled = enabled, onToggle = { onUpdate(!checked) })
            }
        }
        "int", "float" -> {
            val isInt = field.kind == "int"
            val numVal = (currentValue as? Number)?.toDouble()
                ?: (field.defaultValue as? Number)?.toDouble()
                ?: if (field.hasRange) field.min else 0.0
            if (field.hasRange && field.max > field.min) {
                var sliderVal by remember(numVal) { mutableFloatStateOf(numVal.toFloat().coerceIn(field.min.toFloat(), field.max.toFloat())) }
                val step = if (field.step > 0) field.step else if (isInt) 1.0 else 0.0
                val displayText = if (isInt) sliderVal.roundToInt().toString()
                    else String.format(java.util.Locale.US, "%.2f", sliderVal).trimEnd('0').trimEnd('.')
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceVariant.copy(alpha = 0.35f), shape)
                        .border(1.dp, colors.outline, shape)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f).padding(end = 8.dp)) { headerLabel() }
                        Text(
                            displayText,
                            Modifier
                                .background(colors.primaryContainer, shape)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = colors.primary,
                        )
                    }
                    Slider(
                        value = sliderVal,
                        onValueChange = { raw ->
                            val snapped = if (step > 0) {
                                val stepsFromMin = ((raw - field.min) / step).roundToInt()
                                (field.min + stepsFromMin * step).coerceIn(field.min, field.max).toFloat()
                            } else raw
                            sliderVal = snapped
                        },
                        onValueChangeFinished = {
                            if (isInt) onUpdate(sliderVal.roundToInt())
                            else onUpdate((sliderVal.toDouble() * 1000.0).roundToInt() / 1000.0)
                        },
                        valueRange = field.min.toFloat()..field.max.toFloat(),
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth().height(28.dp),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            if (isInt) field.min.roundToInt().toString() else field.min.toString(),
                            fontSize = 10.sp,
                            color = colors.onSurfaceVariant,
                        )
                        Text(
                            if (isInt) field.max.roundToInt().toString() else field.max.toString(),
                            fontSize = 10.sp,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            } else {
                var draft by remember(numVal) {
                    mutableStateOf(if (isInt) numVal.roundToInt().toString() else numVal.toString())
                }
                val step = if (field.step > 0) field.step else if (isInt) 1.0 else 0.1
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceVariant.copy(alpha = 0.35f), shape)
                        .border(1.dp, colors.outline, shape)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f).padding(end = 8.dp)) { headerLabel() }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = {
                                val next = numVal - step
                                if (isInt) { draft = next.roundToInt().toString(); onUpdate(next.roundToInt()) }
                                else { val r = (next * 100.0).roundToInt() / 100.0; draft = r.toString(); onUpdate(r) }
                            },
                            enabled = enabled,
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(30.dp),
                        ) { Text("−", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { text ->
                                draft = text
                                if (isInt) text.trim().toLongOrNull()?.let { onUpdate(it) }
                                else text.trim().toDoubleOrNull()?.let { onUpdate(it) }
                            },
                            enabled = enabled,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            textStyle = LocalTextStyle.current.copy(fontSize = 12.sp, fontFamily = FontFamily.Monospace),
                            modifier = Modifier.width(82.dp),
                        )
                        TextButton(
                            onClick = {
                                val next = numVal + step
                                if (isInt) { draft = next.roundToInt().toString(); onUpdate(next.roundToInt()) }
                                else { val r = (next * 100.0).roundToInt() / 100.0; draft = r.toString(); onUpdate(r) }
                            },
                            enabled = enabled,
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(30.dp),
                        ) { Text("+", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
        "enum" -> {
            val currentStr = currentValue?.toString().orEmpty().ifBlank { field.enumValues.firstOrNull().orEmpty() }
            var menuOpen by remember { mutableStateOf(false) }
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceVariant.copy(alpha = 0.35f), shape)
                    .border(1.dp, colors.outline, shape)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f).padding(end = 10.dp)) { headerLabel() }
                Box {
                    Text(
                        "$currentStr ⌄",
                        Modifier
                            .clip(btnShape)
                            .background(colors.primaryContainer)
                            .border(1.dp, colors.primary, btnShape)
                            .clickable(enabled = enabled && field.enumValues.isNotEmpty()) { menuOpen = true }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                    )
                    LauncherSelectMenu(menuOpen, { menuOpen = false }) {
                        field.enumValues.forEach { opt ->
                            DropdownMenuItem(
                                text = { Text(opt, fontSize = 12.sp) },
                                onClick = {
                                    menuOpen = false
                                    onUpdate(opt)
                                },
                            )
                        }
                    }
                }
            }
        }
        "string" -> {
            var draft by remember(currentValue) { mutableStateOf(currentValue?.toString().orEmpty()) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceVariant.copy(alpha = 0.35f), shape)
                    .border(1.dp, colors.outline, shape)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                headerLabel()
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it; onUpdate(it) },
                    enabled = enabled,
                    singleLine = true,
                    textStyle = LocalTextStyle.current.copy(fontSize = 12.sp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        else -> {
            var expanded by rememberSaveable(field.key) { mutableStateOf(false) }
            val serialized = remember(currentValue) {
                when (currentValue) {
                    is JSONObject -> currentValue.toString(2)
                    is JSONArray -> currentValue.toString(2)
                    else -> currentValue?.toString() ?: if (field.kind == "array") "[]" else "{}"
                }
            }
            var draft by remember(serialized) { mutableStateOf(serialized) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceVariant.copy(alpha = 0.28f), shape)
                    .border(1.dp, colors.outline, shape)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().clickable { expanded = !expanded },
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f).padding(end = 8.dp)) { headerLabel() }
                    Text(
                        if (expanded) "▴" else "▾",
                        fontSize = 12.sp,
                        color = colors.primary,
                    )
                }
                if (expanded) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { text ->
                            draft = text
                            if (field.kind == "array") runCatching { JSONArray(text) }.getOrNull()?.let(onUpdate)
                            else runCatching { JSONObject(text) }.getOrNull()?.let(onUpdate)
                        },
                        enabled = enabled,
                        textStyle = LocalTextStyle.current.copy(fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp, max = 180.dp),
                    )
                }
            }
        }
    }
}
