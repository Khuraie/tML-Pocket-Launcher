package app.com.tmlpocket.feature.game

import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.com.tmlpocket.R
import app.com.tmlpocket.core.platform.AndroidBridge
import app.com.tmlpocket.core.platform.NativeCoreClr
import app.com.tmlpocket.feature.launcher.LauncherSettings
import app.com.tmlpocket.feature.launcher.ui.LauncherTheme
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** The bounded Compose host owns only the floating control's hit area. SDL receives the rest. */
internal class GameToolsOverlay(private val activity: GameHostActivity) : FrameLayout(activity) {
    private val settings = LauncherSettings(activity)
    private val strings = settings.localizedContext()
    private val appearance = settings.read()
    private val preferences = activity.gameToolsPreferences
    private var autoShowKeyboard by mutableStateOf(activity.isAutoShowGameKeyboardEnabled)
    private var horizontal = preferences.getFloat("x", 1f)
    private var vertical = preferences.getFloat("y", .25f)
    private var edge by
        mutableIntStateOf(
            preferences.getInt("edge", if (horizontal < .5f) Gravity.LEFT else Gravity.RIGHT)
        )
    private var tucked by mutableStateOf(true)
    private var menuOpen by mutableStateOf(false)
    private var sharing by mutableStateOf(false)
    private var simulateMouse by mutableStateOf(preferences.getBoolean("simulateMouse", false))
    private var showFps by mutableStateOf(preferences.getBoolean("fps", false))
    private var hideFpsInInventory by mutableStateOf(preferences.getBoolean("hideFpsInInventory", false))
    private var visibleToUser by mutableStateOf(false)
    private val control = ComposeView(context)
    private val fps =
        object : GameDisplayView(activity) {
            @Composable
            override fun Content() {
                if (!showFps || tucked || !visibleToUser) return
                if (hideFpsInInventory) {
                    var inventoryOpen by remember { mutableStateOf(AndroidBridge.isInventoryOpen()) }
                    LaunchedEffect(Unit) {
                        while (true) {
                            inventoryOpen = AndroidBridge.isInventoryOpen()
                            delay(50)
                        }
                    }
                    if (inventoryOpen) return
                }
                var value by remember { mutableStateOf("") }
                LaunchedEffect(Unit) {
                    while (true) {
                        val pssKiB = AndroidBridge.recentProcessPssKiB()
                        val ram = if (pssKiB > 0) "${(pssKiB + 512L) / 1024} MiB" else "—"
                        value =
                            strings.getString(
                                R.string.game_tools_performance_value,
                                AndroidBridge.recentFrameRate(),
                                ram,
                            )
                        delay(1000)
                    }
                }
                Text(
                    value,
                    Modifier.background(Color(0xcf142137), RoundedCornerShape(8.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    color = Color.White,
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    fontFamily = FontFamily.Monospace,
                    textAlign = TextAlign.Center,
                )
            }
        }
    private val horizontalEdge
        get() = edge == Gravity.TOP || edge == Gravity.BOTTOM

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    init {
        activity.setTouchMouseEnabled(simulateMouse)
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        visibility = GONE
        control.setContent {
            LauncherTheme(appearance) {
                if (tucked) Handle() else Ball()
                if (menuOpen) ToolsMenu()
            }
        }
        addView(control)
        addView(fps, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        sizeControls()
    }

    @Composable
    private fun Handle() {
        val restore = strings.getString(R.string.game_tools_restore)
        Box(
            Modifier.fillMaxSize()
                .clickable(role = Role.Button, onClickLabel = restore) { tuckControl(false) }
                .semantics { contentDescription = restore },
            contentAlignment = Alignment.Center,
        ) {
            val shape = RoundedCornerShape(3.dp)
            Box(
                Modifier.size(
                        if (horizontalEdge) 30.dp else 5.dp,
                        if (horizontalEdge) 5.dp else 30.dp,
                    )
                    .background(Color.White.copy(alpha = .4f), shape)
                    .border(1.dp, Color.Black.copy(alpha = .4f), shape)
            )
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun Ball() {
        val label = strings.getString(R.string.game_tools)
        val gesture = remember { DragGesture() }
        Image(
            painterResource(R.drawable.pocket_launcher_foreground),
            label,
            Modifier.fillMaxSize()
                .background(Color(0xcf142137), CircleShape)
                .border(1.dp, Color(0x669bb7df), CircleShape)
                .pointerInteropFilter { gesture.touch(it) }
                .semantics {
                    role = Role.Button
                    onClick {
                        menuOpen = true
                        true
                    }
                }
                .padding(4.dp),
        )
    }

    private inner class DragGesture {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var originX = 0
        private var originY = 0
        private var dragging = false

        fun touch(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    originX = control.left
                    originY = control.top
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (hypot(dx, dy) > slop) dragging = true
                    if (dragging) {
                        horizontal =
                            ((originX + dx - leftLimit) / travelX.coerceAtLeast(1)).coerceIn(0f, 1f)
                        vertical =
                            ((originY + dy - topLimit) / travelY.coerceAtLeast(1)).coerceIn(0f, 1f)
                        requestLayout()
                    }
                }
                MotionEvent.ACTION_UP ->
                    if (dragging) {
                        preferences.edit().putFloat("x", horizontal).putFloat("y", vertical).apply()
                    } else menuOpen = true
            }
            return true
        }
    }

    private fun tuckControl(value: Boolean) {
        if (value) {
            val left = control.left - leftLimit
            val right = rightLimit - control.right
            val top = control.top - topLimit
            val bottom = bottomLimit - control.bottom
            edge =
                when (minOf(left, right, top, bottom)) {
                    left -> Gravity.LEFT
                    right -> Gravity.RIGHT
                    top -> Gravity.TOP
                    else -> Gravity.BOTTOM
                }
            preferences.edit().putInt("edge", edge).apply()
        }
        tucked = value
        sizeControls()
    }

    private fun sizeControls() {
        control.layoutParams =
            when {
                !tucked -> LayoutParams(dp(44), dp(44))
                horizontalEdge -> LayoutParams(dp(48), dp(20))
                else -> LayoutParams(dp(20), dp(48))
            }
        fps.visibility = if (showFps && !tucked) VISIBLE else GONE
    }

    @Composable
    private fun ToolsMenu() {
        Dialog(onDismissRequest = { closeMenu() }) {
            Surface(shape = MaterialTheme.shapes.large, tonalElevation = 6.dp) {
                Column(
                    Modifier.widthIn(max = 440.dp).padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    Text(
                        strings.getString(R.string.game_tools),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Column(
                        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                    ) {
                        MenuAction(R.string.game_tools_edit_controls) {
                            editLayout(GameLayoutEditor.CONTROLS)
                        }
                        MenuAction(R.string.game_tools_edit_inventory) {
                            editLayout(GameLayoutEditor.INVENTORY)
                        }
                        MenuAction(R.string.game_tools_edit_hud) {
                            editLayout(GameLayoutEditor.HUD)
                        }
                        MenuAction(R.string.game_tools_edit_title) {
                            editLayout(GameLayoutEditor.TITLE)
                        }
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable(role = Role.Switch) {
                                    simulateMouse = !simulateMouse
                                    activity.setTouchMouseEnabled(simulateMouse)
                                    preferences
                                        .edit()
                                        .putBoolean("simulateMouse", simulateMouse)
                                        .apply()
                                }
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                strings.getString(R.string.game_tools_simulate_mouse),
                                Modifier.weight(1f),
                            )
                            Switch(simulateMouse, onCheckedChange = null)
                        }
                        Row(
                            Modifier.fillMaxWidth()
                                .toggleable(
                                    value = autoShowKeyboard,
                                    role = Role.Switch,
                                    onValueChange = { enabled ->
                                        autoShowKeyboard = enabled
                                        activity.setAutoShowGameKeyboardEnabled(enabled)
                                    },
                                )
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                strings.getString(R.string.game_tools_auto_show_keyboard),
                                Modifier.weight(1f),
                            )
                            Switch(autoShowKeyboard, onCheckedChange = null)
                        }
                        MenuAction(R.string.game_tools_keyboard) {
                            AndroidBridge.postKeyboardRequest()
                        }
                        MenuAction(
                            if (showFps) R.string.game_tools_hide_fps
                            else R.string.game_tools_show_fps
                        ) {
                            showFps = !showFps
                            preferences.edit().putBoolean("fps", showFps).apply()
                            sizeControls()
                        }
                        InventoryFpsSwitch()
                        MenuAction(R.string.game_tools_share, enabled = !sharing) {
                            shareDiagnostics()
                        }
                        MenuAction(R.string.game_tools_tuck) { tuckControl(true) }
                    }
                    TextButton(
                        modifier = Modifier.align(Alignment.End),
                        onClick = { closeMenu() },
                    ) {
                        Text(strings.getString(R.string.close))
                    }
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    @Composable
    private fun InventoryFpsSwitch() {
        val label = when (strings.resources.configuration.locale.language) {
            "zh" -> "打开背包时隐藏悬浮 FPS"
            else -> "Hide floating FPS while inventory is open"
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, Modifier.weight(1f))
            Switch(
                checked = hideFpsInInventory,
                onCheckedChange = { enabled ->
                    hideFpsInInventory = enabled
                    preferences.edit().putBoolean("hideFpsInInventory", enabled).apply()
                },
                modifier = Modifier.semantics { contentDescription = label },
            )
        }
    }

    @Composable
    private fun MenuAction(label: Int, enabled: Boolean = true, run: () -> Unit) {
        TextButton(
            onClick = {
                closeMenu()
                run()
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
        ) {
            Text(strings.getString(label), Modifier.fillMaxWidth())
        }
    }

    private fun editLayout(editor: GameLayoutEditor) {
        if (!NativeCoreClr.nativeRequestControlEditor(editor.code, false)) {
            activity.showNotice(
                strings.getString(
                    if (editor == GameLayoutEditor.TITLE) R.string.game_tools_edit_title_unavailable
                    else R.string.game_tools_edit_controls_unavailable
                ),
                false,
            )
        }
    }

    fun closeMenu(): Boolean {
        val open = menuOpen
        menuOpen = false
        return open
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        visibleToUser = isVisible
        if (!isVisible) closeMenu()
    }

    private val cutout
        get() = if (Build.VERSION.SDK_INT >= 28) rootWindowInsets?.displayCutout else null

    private val leftLimit
        get() = dp(6) + (cutout?.safeInsetLeft ?: 0)

    private val topLimit
        get() = dp(6) + (cutout?.safeInsetTop ?: 0)

    private val rightLimit
        get() = width - dp(6) - (cutout?.safeInsetRight ?: 0)

    private val bottomLimit
        get() = height - dp(6) - (cutout?.safeInsetBottom ?: 0)

    private val travelX
        get() = (rightLimit - leftLimit - control.measuredWidth).coerceAtLeast(0)

    private val travelY
        get() = (bottomLimit - topLimit - control.measuredHeight).coerceAtLeast(0)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val x =
            leftLimit +
                when {
                    tucked && edge == Gravity.LEFT -> 0
                    tucked && edge == Gravity.RIGHT -> travelX
                    else -> (travelX * horizontal).roundToInt()
                }
        val y =
            topLimit +
                when {
                    tucked && edge == Gravity.TOP -> 0
                    tucked && edge == Gravity.BOTTOM -> travelY
                    else -> (travelY * vertical).roundToInt()
                }
        control.layout(x, y, x + control.measuredWidth, y + control.measuredHeight)
        if (fps.visibility == VISIBLE) {
            val left =
                (x + (control.width - fps.measuredWidth) / 2).coerceIn(
                    leftLimit,
                    (rightLimit - fps.measuredWidth).coerceAtLeast(leftLimit),
                )
            val below = control.bottom + dp(4)
            val top =
                if (below + fps.measuredHeight <= bottomLimit) below
                else (y - dp(4) - fps.measuredHeight).coerceAtLeast(topLimit)
            fps.layout(left, top, left + fps.measuredWidth, top + fps.measuredHeight)
        }
    }

    private fun shareDiagnostics() {
        if (sharing) return
        sharing = true
        activity.showNotice(strings.getString(R.string.game_tools_preparing), false)
        kotlin.concurrent.thread(name = "game-diagnostics") {
            val archive = runCatching { GameCrashReports.shareRun(activity.applicationContext) }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                sharing = false
                archive
                    .mapCatching {
                        activity.startActivity(
                            GameCrashReports.shareIntent(it, strings.getString(R.string.share))
                        )
                    }
                    .onFailure {
                        android.util.Log.e(
                            "tMLPocketLauncher",
                            "Game diagnostics export failed",
                            it,
                        )
                        activity.showNotice(
                            strings.getString(R.string.game_tools_share_failed),
                            true,
                        )
                    }
            }
        }
    }
}
