package app.com.tmlpocket.feature.game

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import app.com.tmlpocket.R
import java.text.DateFormat
import java.util.Date
import org.json.JSONObject
import kotlin.math.roundToInt

internal class GameSaveBackupPanel(
    context: Context,
    private val onBack: () -> Unit,
    private val onClose: () -> Unit,
    private val request: (String, JSONObject, (Result<JSONObject>) -> Unit) -> Unit,
) : LinearLayout(context) {
    private companion object {
        val textColor = 0xfff3f7fa.toInt()
        val hintColor = 0xffc1d1da.toInt()
        val mint = 0xffa4ddcf.toInt()
        val warning = 0xffffc4bd.toInt()
        val slots = listOf("auto1", "auto2", "manual1", "manual2")
    }

    private data class Entry(val id: String, val created: Long, val reason: String)
    private data class Snapshot(val enabled: Boolean, val available: Boolean, val contextId: String, val entries: Map<String, Entry>)
    private data class Operation(val action: String, val params: JSONObject, val title: String, val confirmation: String)

    private val body = LinearLayout(context).apply { orientation = VERTICAL }
    private val scroll = ScrollView(context).apply { addView(body) }
    private var state: Snapshot? = null
    private var confirmation: Operation? = null
    private var choosingImportSlot = false
    var importing = false
        private set
    private var busy = false
    private var feedback = ""
    private var failed = false

    init {
        orientation = VERTICAL
        isClickable = true
        setPadding(dp(10), 0, dp(10), dp(4))
        background = shape(0xff192735.toInt(), 12, 0xff8496a3.toInt())
        val header = row()
        header.addView(navButton(R.drawable.launcher_arrow, R.string.game_backup_back, ::back).apply { rotation = 180f }, LayoutParams(dp(34), MATCH_PARENT))
        header.addView(label(s(R.string.game_tools_backups), 15f), LayoutParams(0, WRAP_CONTENT, 1f))
        header.addView(navButton(R.drawable.launcher_close, R.string.close, onClose), LayoutParams(dp(36), MATCH_PARENT))
        addView(header, LayoutParams(MATCH_PARENT, dp(39)))
        addView(scroll, LayoutParams(MATCH_PARENT, 0, 1f))
    }

    fun open() {
        visibility = VISIBLE
        confirmation = null
        scroll.scrollTo(0, 0)
        if (busy) render() else refresh()
    }

    fun hide() {
        visibility = GONE
        confirmation = null
        choosingImportSlot = false
    }

    fun back() {
        when {
            confirmation != null -> confirmation = null
            choosingImportSlot -> choosingImportSlot = false
            else -> { onBack(); return }
        }
        render()
    }

    private fun refresh(message: String = "", error: Boolean = false) {
        if (busy) return
        state = null
        feedback = message
        failed = error
        runRequest("list", JSONObject()) { result ->
            result.mapCatching { raw ->
                val entries = mutableMapOf<String, Entry>()
                val list = raw.getJSONArray("slots")
                for (i in 0 until list.length()) {
                    val entry = list.getJSONObject(i)
                    val slot = entry.getString("slot")
                    val id = entry.getString("id")
                    require(slot in slots && id.isNotBlank() && slot !in entries)
                    entries[slot] = Entry(id, entry.getLong("created"), entry.optString("reason"))
                }
                Snapshot(raw.getBoolean("enabled"), raw.getBoolean("available"), raw.getString("context"), entries)
            }.onSuccess { state = it }.onFailure {
                feedback = listOf(message, errorMessage(it)).filter(String::isNotBlank).joinToString("\n")
                failed = true
            }
            render()
        }
    }

    private fun runRequest(action: String, params: JSONObject, finished: (Result<JSONObject>) -> Unit) {
        busy = true
        render()
        request(action, params) { result ->
            busy = false
            finished(result)
        }
    }

    private fun applyAction(action: String, params: JSONObject) {
        if (busy) return
        confirmation = null
        feedback = ""
        failed = false
        choosingImportSlot = false
        importing = action == "import"
        runRequest(action, params) { result ->
            importing = false
            val error = result.exceptionOrNull()
            val message = if (error != null) errorMessage(error) else s(when (action) {
                "import" -> R.string.game_backup_imported
                "create" -> R.string.game_backup_saved
                "restore" -> R.string.game_backup_restored
                "delete" -> R.string.game_backup_deleted
                else -> R.string.game_backup_updated
            })
            refresh(message, error != null)
        }
    }

    private fun errorMessage(error: Throwable) = error.localizedMessage?.takeIf { it.isNotBlank() } ?: s(R.string.game_backup_error)

    private fun render() {
        if (visibility != VISIBLE) return
        body.removeAllViews()
        val pending = confirmation
        if (pending != null) {
            body.addView(label(pending.confirmation, 13f).apply { setPadding(dp(4), dp(12), dp(4), dp(12)) })
            val choices = row().apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
            choices.addView(button(s(android.R.string.cancel)) { back() })
            choices.addView(button(pending.title, if (pending.action == "delete") warning else mint) {
                applyAction(pending.action, pending.params)
            }, gap())
            body.addView(choices)
            return
        }
        val snapshot = state
        if (choosingImportSlot && snapshot != null) {
            status(s(R.string.game_backup_import_choose))
            slots.forEachIndexed { index, slot -> if (index >= 2) addSlot(snapshot, slot, index) }
            return
        }
        if (feedback.isNotEmpty()) status(feedback, if (failed) warning else mint)
        if (busy) status(s(if (snapshot == null) R.string.game_backup_loading else R.string.game_backup_working))
        if (snapshot != null) {
            val top = row().apply { minimumHeight = dp(37) }
            val toggle = Switch(context).apply {
                text = s(R.string.game_backup_auto)
                textSize = 12f
                setTextColor(textColor)
                setPadding(dp(8), dp(4), dp(8), dp(4))
                switchPadding = dp(4)
                background = shape(0xff293b4b.toInt(), 6, 0xff435a6b.toInt())
                isChecked = snapshot.enabled
                isEnabled = !busy
                thumbTintList = ColorStateList.valueOf(if (isChecked) mint else hintColor)
                setOnCheckedChangeListener { _, checked -> applyAction("setAuto", JSONObject().put("enabled", checked)) }
            }
            top.addView(toggle, LayoutParams(0, MATCH_PARENT, 1f))
            top.addView(button(s(R.string.game_backup_import), mint) {
                choosingImportSlot = true
                render()
                scroll.scrollTo(0, 0)
            }.apply { textSize = 12f }, LayoutParams(0, MATCH_PARENT, 1f).apply { marginStart = dp(4) })
            body.addView(top, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            body.addView(label(s(R.string.game_backup_auto_hint), 9f, hintColor).apply { setPadding(dp(2), dp(3), 0, 0) })
            slots.forEachIndexed { index, slot ->
                if (index % 2 == 0) body.addView(label(s(if (index == 0) R.string.game_backup_auto_group else R.string.game_backup_manual_group), 10f, mint).apply {
                    setPadding(dp(2), dp(9), 0, dp(2))
                })
                addSlot(snapshot, slot, index)
            }
            if (!snapshot.available) status(s(R.string.game_backup_unavailable))
        }
        val footer = row().apply { setPadding(0, dp(4), 0, 0) }
        footer.addView(label(s(R.string.game_backup_scope), 9f, hintColor), LayoutParams(0, WRAP_CONTENT, 1f))
        footer.addView(button(s(R.string.game_backup_refresh)) { refresh() }, gap())
        body.addView(footer)
    }

    private fun addSlot(snapshot: Snapshot, slot: String, index: Int) {
        val manual = index >= 2
        val name = context.getString(if (manual) R.string.game_backup_manual_slot else R.string.game_backup_auto_slot, index % 2 + 1)
        val entry = snapshot.entries[slot]
        val details = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(label(name, 12f))
            addView(label(entry?.let(::description) ?: s(R.string.game_backup_empty), 9f, hintColor))
        }
        val actions = row().apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        fun action(verb: String, title: Int, question: Int?, color: Int, enabled: Boolean = true) {
            val caption = s(title)
            val view = button(caption, color, enabled) {
                val params = JSONObject().put("slot", slot).put("expectedId", entry?.id.orEmpty()).put("context", snapshot.contextId)
                if (question == null) applyAction(verb, params) else {
                    confirmation = Operation(verb, params, caption, context.getString(question, name))
                    render()
                    scroll.scrollTo(0, 0)
                }
            }
            view.contentDescription = "$name · $caption"
            actions.addView(view, gap())
        }
        if (choosingImportSlot) {
            action("import", R.string.game_backup_import_here, if (entry == null) null else R.string.game_backup_confirm_import, mint)
        } else {
            if (manual) {
                if (entry == null) action("create", R.string.game_backup_create, null, mint, snapshot.available)
                else action("create", R.string.game_backup_overwrite, R.string.game_backup_confirm_overwrite, mint, snapshot.available)
            }
            if (entry != null) {
                action("restore", R.string.game_backup_restore, R.string.game_backup_confirm_restore, textColor)
                action("delete", R.string.game_backup_delete, R.string.game_backup_confirm_delete, warning)
            }
        }
        val stacked = measuredWidth < dp(345) || resources.configuration.fontScale > 1.2f
        val card = row().apply {
            card()
            orientation = if (stacked) VERTICAL else HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(details, if (stacked) LayoutParams(MATCH_PARENT, WRAP_CONTENT) else LayoutParams(0, WRAP_CONTENT, 1f))
            if (actions.childCount > 0) addView(actions, LayoutParams(if (stacked) MATCH_PARENT else WRAP_CONTENT, WRAP_CONTENT))
        }
        body.addView(card, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(3) })
    }

    private fun description(entry: Entry): String {
        val locale = resources.configuration.locales[0]
        val time = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale).format(Date(entry.created))
        val reason = when (entry.reason) {
            "enter" -> R.string.game_backup_enter
            "exit" -> R.string.game_backup_exit
            "manual" -> R.string.game_backup_manual
            else -> return time
        }
        return "$time · ${s(reason)}"
    }

    private fun status(message: String, color: Int = hintColor) {
        body.addView(label(message, 11f, color).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(dp(3), dp(4), dp(3), dp(4))
        })
    }

    private fun row() = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; isBaselineAligned = false }
    private fun LinearLayout.card() {
        minimumHeight = dp(37)
        setPadding(dp(8), dp(4), dp(6), dp(4))
        background = shape(0xff293b4b.toInt(), 6, 0xff435a6b.toInt())
    }
    private fun label(value: String, size: Float, color: Int = textColor) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(color)
        includeFontPadding = false
    }
    private fun navButton(icon: Int, title: Int, click: () -> Unit) = ImageButton(context).apply {
        setImageResource(icon)
        contentDescription = s(title)
        setColorFilter(textColor)
        setPadding(dp(8), dp(8), dp(8), dp(8))
        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        background = RippleDrawable(ColorStateList.valueOf(0x4487d8bd), shape(0x00192735, 12), null)
        setOnClickListener { click() }
    }
    private fun button(title: String, tone: Int = textColor, enabled: Boolean = true, click: () -> Unit) = Button(context).apply {
        setAllCaps(false)
        text = title
        textSize = 10f
        includeFontPadding = false
        setTextColor(tone)
        setMinWidth(0)
        minimumWidth = 0
        setMinHeight(0)
        minimumHeight = dp(27)
        setPadding(dp(7), dp(3), dp(7), dp(3))
        stateListAnimator = null
        val fill = when (tone) { mint -> 0xff29484a.toInt(); warning -> 0xff393e4a.toInt(); else -> 0xff334b5b.toInt() }
        backgroundTintList = null
        background = RippleDrawable(ColorStateList.valueOf(0x4487d8bd), shape(fill, 5, 0xff536775.toInt()), null)
        isEnabled = enabled && !busy
        alpha = if (isEnabled) 1f else .55f
        setOnClickListener { click() }
    }
    private fun shape(color: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }
    private fun gap() = LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(4) }
    private fun s(id: Int) = context.getString(id)
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if ((w < dp(345)) != (oldw < dp(345))) post { render() }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = View.resolveSize(dp(404), widthMeasureSpec)
        val height = View.resolveSize(dp(324), heightMeasureSpec)
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }
}
