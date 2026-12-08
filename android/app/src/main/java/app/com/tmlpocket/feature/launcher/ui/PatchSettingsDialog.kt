package app.com.tmlpocket.feature.launcher.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.com.tmlpocket.R
import org.json.JSONArray
import org.json.JSONObject

@Composable
internal fun PatchArtwork(mod: String, data: String?, preview: String?) {
    val placeholder: @Composable () -> Unit = {
        Icon(painterResource(R.drawable.launcher_mod), null, Modifier.size(36.dp))
    }
    Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
        if (mod.isEmpty()) Image(painterResource(R.drawable.launcher_tmodloader), null, Modifier.fillMaxSize())
        else if (data?.startsWith("data:image/") == true) LibraryThumbnail(data, placeholder)
        else if (preview != null) StoreImage(preview, null, Modifier.fillMaxSize(), placeholder)
        else placeholder()
    }
}

@Composable
internal fun PatchSettingsDialog(ui: LauncherUi, patch: JSONObject, close: () -> Unit) {
    val id = patch.getString("id")
    val builtin = patch.optBoolean("builtin")
    val code = patch.optBoolean("codePatch")
    val legacy = !builtin && !code
    val name = patch.getString("name").let { if (builtin) ui.t(it) else it }
    val fields = patch.optJSONArray("settings").objects()
    val saved = patch.optJSONObject("values") ?: JSONObject()
    val defaults = JSONObject().apply { fields.forEach { put(it.getString("key"), it.get("default")) } }
    var draft by rememberSaveable { mutableStateOf(saved.toString()) }
    val values = JSONObject(draft)
    fun change(key: String, value: Any) { draft = JSONObject(draft).put(key, value).toString() }
    val initialArgs = patch.optJSONArray("launchArguments").libraryStrings().joinToString("\n")
    var arguments by rememberSaveable { mutableStateOf(initialArgs) }
    var saving by remember { mutableStateOf(false) }
    val ready = !ui.state.optBoolean("busy") && !saving
    val instance = ui.state.getString("activeInstance")
    val dirty = arguments != initialArgs || draft != saved.toString()
    val valid = fields.all { field ->
        field.getString("type") != "integer" ||
            values.optString(field.getString("key")).toIntOrNull()?.let { it in field.getInt("min")..field.getInt("max") } == true
    }
    LauncherAlertDialog(onDismissRequest = close, title = { Text(name) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (patch.optBoolean("required")) {
                Text(ui.t(if (patch.optString("targetMod").isEmpty()) "必需" else "自动适配"))
            } else if (code && !patch.optBoolean("enabled")) {
                LibraryConfirm(ui,"启用",name,ui.t("此补丁将在游戏进程内运行，可访问游戏文件和存档。确认信任此来源？"),ready) {
                    ui.action("patches.toggle",params("id" to id,"enabled" to true,"revision" to patch.getString("revision")))
                }
            } else if (id != "mobile-perf") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(ui.t("启用"), Modifier.weight(1f))
                    LauncherSwitch(patch.optBoolean("enabled"), enabled = ready, onCheckedChange = {
                        ui.action("patches.toggle", params("id" to id,"enabled" to it))
                    })
                }
            }
            when (id) {
                "mobile-framerate" -> Choice(ui,"游戏帧率上限",ui.preferences.optString("gameFrameRateCap","60"),
                    linkedMapOf("60" to "60 FPS","120" to "120 FPS","0" to "无限制")) { ui.save("gameFrameRateCap", it.toInt()) }
                "mobile-perf" -> EngineEffectsSettings(ui)
                "mobile-touch" -> InputSettings(ui)
                else -> if (patch.optBoolean("required") && fields.isEmpty()) Text(ui.t("此补丁随游戏自动应用。"))
            }
            for (field in fields) {
                val key = field.getString("key")
                val label = field.getString("label").let { if (builtin) ui.t(it) else it }
                when (field.getString("type")) {
                    "boolean" -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f))
                        LauncherSwitch(values.getBoolean(key), enabled = ready, onCheckedChange = { change(key,it) })
                    }
                    "integer" -> OutlinedTextField(values.optString(key), { change(key,it) }, label = { Text(label) },
                        supportingText = { Text(field.getInt("min").toString() + " – " + field.getInt("max")) },
                        modifier = Modifier.fillMaxWidth(), enabled = ready, singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                    "choice" -> LibraryChoice(label, values.getString(key), field.getJSONArray("choices").libraryStrings().map { it to it }) { change(key,it) }
                }
            }
            if (legacy) OutlinedTextField(arguments, { arguments = it }, label = { Text(ui.t("启动参数（每行一项）")) },
                modifier = Modifier.fillMaxWidth(), enabled = ready, minLines = 2)
            if (fields.isNotEmpty() || legacy) TextButton(enabled = ready, onClick = {
                draft = defaults.toString()
                if (legacy) arguments = patch.optJSONArray("defaultArguments").libraryStrings().joinToString("\n")
            }) { Text(ui.t("恢复默认")) }
            Text(ui.t("更改在下次启动生效"))
            if (!builtin) LibraryConfirm(ui,"移除",name,ui.t(if (code) "移除此实例的补丁功能？" else "删除此补丁的启动参数清单；游戏文件与存档保留。"),ready) {
                ui.action("patches.delete",params("id" to id))
            }
        }
    }, confirmButton = {
        if (fields.isNotEmpty() || legacy) Button(enabled = ready && valid && dirty, onClick = {
            val payload = params("instance" to instance, "id" to id, "revision" to patch.optString("revision"))
            if (legacy) payload.put("arguments",JSONArray(if (arguments.isEmpty()) emptyList() else arguments.lines()))
            else {
                fields.filter { it.getString("type") == "integer" }.forEach {
                    val key = it.getString("key")
                    values.put(key, values.optString(key).toInt())
                }
                payload.put("values", values)
            }
            saving = true
            ui.run { try { ui.request("patches.configure", payload); close() } finally { saving = false } }
        }) { Text(ui.t("保存")) }
    }, dismissButton = { TextButton(onClick = close) { Text(ui.t("关闭")) } })
}
