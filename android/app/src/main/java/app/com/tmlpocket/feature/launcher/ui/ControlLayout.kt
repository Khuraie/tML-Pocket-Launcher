package app.com.tmlpocket.feature.launcher.ui

import androidx.compose.runtime.*
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import org.json.JSONArray
import org.json.JSONObject

internal val gameActions =
    """Jump Grapple Heal Mana Buff Mount SmartInteract SmartCursor AimModeToggle TargetLockToggle Interact UseItem Inventory Map MapStyle Settings Chat ZoomIn ZoomOut QuickPotions Zoom RadialMenu Unbound SwapUseInteract CycleUseProfile QuickMount AutoSelect Loadout1 Loadout2 Loadout3 SwitchLoadout ModKeybind LauncherControl KeyboardKey ToggleGameControls MapAlphaCycle TogglePointerMode PerformanceDisplay ShowKeyboard PreviousHotbarSlot NextHotbarSlot MouseMiddle MouseLeftAndRight"""
        .split(" ")
internal val actionLabels =
    "跳跃|钩爪|治疗|魔力|增益|坐骑|智能互动|智能光标|瞄准模式|锁定|互动|使用物品|背包|地图|地图样式|设置|聊天|放大|缩小|药水|缩放|轮盘|无绑定|使用／互动|切换使用模式|快速坐骑|自动选择|装备配置 1|装备配置 2|装备配置 3|切换装备配置|模组按键|扩展控件|键盘按键|隐藏／显示游戏控制|循环地图透明度|切换触屏和鼠标|性能显示|弹出输入法|快捷栏上一格|快捷栏下一格|鼠标中键|鼠标左右键同按"
        .split('|')
private val controlKinds = mapOf("Joystick" to 0, "Button" to 1, "RadialMenu" to 2, "Touchpad" to 4)
internal val stickRoles = listOf("Move", "Aim", "Grapple", "Unbound")

internal fun JSONObject.index(key: String, names: List<String>, fallback: Int = 0): Int =
    optString(key).let { it.toIntOrNull() ?: names.indexOf(it) }.takeIf { it in names.indices }
        ?: fallback

internal fun JSONObject.num(key: String, default: Float) =
    optDouble(key, default.toDouble()).toFloat().takeIf { it.isFinite() } ?: default

internal fun JSONObject.merged(vararg entries: Pair<String, Any?>): JSONObject =
    JSONObject().also { out ->
        keys().forEach { out.put(it, get(it)) }
        entries.forEach { (key, value) -> out.put(key, value) }
    }

internal val JSONObject.launcherData
    get() = optJSONObject("Launcher")?.optJSONObject("Data")
internal val JSONObject.paint
    get() = launcherData ?: optJSONObject("Appearance")?.optJSONObject("Data")
internal val JSONObject.kind
    get() = optString("Kind").let { controlKinds[it] ?: it.toIntOrNull()?.takeIf(controlKinds.values::contains) ?: 1 }

private fun JSONObject.modButtonName(): String? {
    if (kind != 1) return null
    val code = launcherData?.optString("keycode").orEmpty()
    val key = when {
        code.startsWith("TRIGGER_") && '/' in code -> code.removePrefix("TRIGGER_")
        gameActions[index("Action", gameActions)] == "ModKeybind" -> optString("ModKeybind")
        else -> return null
    }
    return optString("Name").trim().ifBlank { key.substringAfter('/').ifBlank { key } }.takeIf(String::isNotBlank)
}

internal fun JSONObject.controlName(ui: ControlUi): String =
    modButtonName() ?: launcherData?.optString("name")?.takeIf(String::isNotBlank)
        ?: optString("Name").takeIf(String::isNotBlank)
        ?: ui.t(
            when (kind) {
                0 -> listOf("移动", "瞄准", "钩爪摇杆", "未绑定摇杆")[index("JoystickRole", stickRoles)]
                2 -> "轮盘"
                4 -> "触控板"
                else -> actionLabels[index("Action", gameActions)]
            }
        )

internal data class ControlBounds(val x: Float, val y: Float, val width: Float, val height: Float)

internal fun controlBounds(control: JSONObject, profile: JSONObject, aspect: Float): ControlBounds {
    val data = control.launcherData
    val scale = profile.num("ControlScale", 1.8f) * min(aspect / 1920f, 1f / 1080f)
    val custom = profile.index("ControlLayout", listOf("Simple", "Advanced", "Custom"), 1) == 2
    val size =
        control.num("Size", 1f).let {
            if (custom && control.kind == 1 && control.index("Action", gameActions) == 12)
                max(1f, it)
            else it
        }
    val diameter = (if (control.kind == 0) 132 else 48) * scale
    val w = ((data?.num("width", .16f) ?: diameter) * size / aspect).coerceIn(.004f, 3f)
    val h = ((data?.num("height", .16f) ?: diameter) * size).coerceIn(.004f, 3f)
    val x = control.num("X", .5f)
    val y = control.num("Y", .5f)
    return ControlBounds(
        if (data != null) x + w / 2 else x.coerceIn(min(.5f, w / 2), max(.5f, 1 - w / 2)),
        if (data != null) y + h / 2 else y.coerceIn(min(.5f, h / 2), max(.5f, 1 - h / 2)),
        w,
        h,
    )
}

internal fun visibleControls(profile: JSONObject, aspect: Float = 16f / 9): List<JSONObject> {
    val mode = profile.index("ControlLayout", listOf("Simple", "Advanced", "Custom"), 1)
    val preset =
        profile
            .optJSONArray("CustomPresets")
            ?.optJSONObject(profile.optInt("ActiveCustomPresetIndex"))
    val saved = preset?.optJSONArray("Controls")
    if (mode == 2 && saved != null && !preset.optBoolean("UseMobileLayoutPositions"))
        return saved.objects()
    val width = 1080f * aspect
    val height = 1080f
    val scale = profile.num("ControlScale", 1.8f) * min(width / 1920f, 1f)
    val edge = profile.num("EdgePadding", 18f) * scale / 2
    val y = height - 104 * scale - edge
    val left = max(width * .19f, 166 * scale + edge) + profile.num("LeftStickOffsetX", 0f)
    val right =
        width - max(width * .145f, 166 * scale + edge) + profile.num("RightStickOffsetX", 0f)
    val ly = y + profile.num("LeftStickOffsetY", 0f)
    val ry = y + profile.num("RightStickOffsetY", 0f)
    val controls = mutableListOf<JSONObject>()
    fun add(id: String, kind: Int, binding: Int, x: Float, y: Float, size: Float = 1f) {
        controls +=
            params(
                "Id" to id,
                "Kind" to kind,
                (if (kind == 0) "JoystickRole" else "Action") to binding,
                "X" to x / width,
                "Y" to y / height,
                "Size" to size,
            )
    }
    fun near(action: Int, leftSide: Boolean, x: Int, y: Int, radius: Int = 24) {
        add(
            "button-" + gameActions[action],
            1,
            action,
            (if (leftSide) left else right) + x * scale,
            (if (leftSide) ly else ry) + y * scale,
            radius / 24f,
        )
    }
    add("joystick-move", 0, 0, left, ly)
    add("joystick-aim", 0, 1, right, ry)
    near(1, false, -106, -84, 32)
    near(0, false, 122, -84, 32)
    near(5, false, 126, 7)
    near(9, false, -104, 80)
    near(7, false, 104, 80)
    near(10, true, -106, -84, 32)
    near(8, true, -96, 80)
    near(11, false, -126, 7, 25)
    val top = max(4f, (6 * scale).toInt().toFloat())
    val side = max(16f, (38 * scale).toInt().toFloat())
    val slot = max(16f, (50 * scale).toInt().toFloat())
    val gap = max(2f, (3 * scale).toInt().toFloat())
    val horizontal = profile.index("HotbarOrientation", listOf("Vertical", "Horizontal")) == 1
    val settingsY = top + (slot + gap) * (if (horizontal) 1 else 4)
    val barWidth = side + (if (horizontal) 10 else 2) * (slot + gap)
    val barHeight = if (horizontal) settingsY - top + side else 5 * slot + 4 * gap
    val savedBar =
        profile.optJSONObject("InterfaceLayout")?.optJSONObject("Regions")?.optJSONObject("Hotbar")
    val barScale = savedBar?.num("Scale", 1f)?.coerceIn(.5f, 2f) ?: 1f
    val bx =
        savedBar?.let { it.num("CenterX", .1f) * width - barWidth * barScale / 2 }
            ?: max(edge, width * .047f)
    val by = savedBar?.let { it.num("CenterY", .2f) * height - barHeight * barScale / 2 } ?: top
    for ((action, offset) in listOf(12 to 0f, 15 to settingsY - top)) {
        add(
            "button-" + gameActions[action],
            1,
            action,
            bx + side * barScale / 2,
            by + (offset + side / 2) * barScale,
            side * barScale / (48 * scale),
        )
    }
    if (mode != 0) {
        near(19, true, 110, -84, 32)
        near(20, true, 104, 80)
    } else {
        near(2, true, 110, -84, 32)
        near(3, true, 128, 7)
        near(4, true, 106, 80)
        near(18, true, 176, 80, 16)
        near(17, false, -176, 80, 16)
    }
    val size = (40 * scale).toInt()
    listOf(37, 16, 14, 13).forEachIndexed { i, action ->
        if (i == 0 || profile.optBoolean("ShowTopButtons", true))
            add(
                "button-" + gameActions[action],
                1,
                action,
                width - edge - size * (4 - i) + size / 2,
                top + size / 2,
                size / (48 * scale),
            )
    }
    if (mode != 2 || saved == null) return controls
    val skins = saved.objects().associateBy { it.optString("Id") }
    return controls.map { c ->
        skins[c.optString("Id")]?.let { skin ->
            c.merged(
                "Name" to skin.opt("Name"),
                "Appearance" to skin.opt("Appearance"),
                "CustomTexture" to skin.opt("CustomTexture"),
            )
        } ?: c
    }
}
