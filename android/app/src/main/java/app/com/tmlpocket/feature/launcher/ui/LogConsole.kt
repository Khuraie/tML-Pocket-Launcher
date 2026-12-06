package app.com.tmlpocket.feature.launcher.ui

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.TextView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

private val surface = 0xff2b282b.toInt()
private val messageColor = 0xffd5d1d4.toInt()
private val muted = 0xffaaa5aa.toInt()
private val info = 0xff68baff.toInt()
private val warn = 0xffffcc59.toInt()
private val error = 0xffff8787.toInt()
private val debug = 0xffb3a6dc.toInt()

private val threadtime = Regex("""^(\d\d-\d\d\s+[\d:.]+\s+\d+\s+\d+)\s+([VDIWEFA])\s+(.+?)\s*: """)
private val tml = Regex("""^\[([\d:.]+)] \[([^\]]+)/([A-Za-z]+)] \[([^\]]+)]: ?""")
private val process = Regex("""^(\d+\.\d+) \[([^\]]+)] ?""")
private val tagged = Regex("""^\[[^\]]+]\s+\[(Info|Warn|Warning|Error|Fatal|Debug|Trace)]""", RegexOption.IGNORE_CASE)

private fun SpannableStringBuilder.colored(value: String, color: Int) {
    val start = length
    append(value)
    setSpan(ForegroundColorSpan(color), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
}

private fun levelColor(level: String): Int = when (level.lowercase()) {
    "info" -> info
    "warn", "warning" -> warn
    "error", "fatal", "assert" -> error
    "debug", "trace", "verbose" -> debug
    else -> muted
}

private val logcatLevels = mapOf("V" to "Verbose", "D" to "Debug", "I" to "Info", "W" to "Warn",
    "E" to "Error", "F" to "Fatal", "A" to "Assert")

private fun SpannableStringBuilder.record(source: String, level: String, message: String, context: String) {
    colored("[$source] [", muted)
    colored(level, levelColor(level))
    colored("]  ", muted)
    append(message)
    colored("  $context", muted)
}

private fun SpannableStringBuilder.appendLogLine(line: String) {
    threadtime.find(line)?.let { match ->
        val (context, priority, tag) = match.destructured
        return record(tag, logcatLevels.getValue(priority), line.substring(match.range.last + 1), context)
    }
    tml.find(line)?.let { match ->
        val (time, thread, level, source) = match.destructured
        return record(source, level.lowercase().replaceFirstChar(Char::uppercaseChar),
            line.substring(match.range.last + 1), "[$time] [$thread]")
    }
    process.find(line)?.let { match ->
        val (time, source) = match.destructured
        val level = when (source) {
            "SDL warning" -> "Warn"
            "SDL error", ".NET error", "error", "stderr", "crash" -> "Error"
            "SDL", ".NET", "stdout", "startup" -> "Info"
            else -> null
        }
        if (level != null) return record(source, level, line.substring(match.range.last + 1), time)
    }
    val start = length
    append(line)
    tagged.find(line)?.groups?.get(1)?.let { level ->
        setSpan(ForegroundColorSpan(levelColor(level.value)), start + level.range.first,
            start + level.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }
}

private fun consoleText(raw: String): CharSequence = SpannableStringBuilder().apply {
    raw.lineSequence().forEachIndexed { index, line ->
        if (index > 0) append('\n')
        appendLogLine(line)
    }
}

private class ConsoleView(context: Context, inset: Int) : HorizontalScrollView(context) {
    val output = TextView(context).apply {
        typeface = Typeface.MONOSPACE
        textSize = 12f
        setTextColor(messageColor)
        highlightColor = 0xff285b85.toInt()
        setTextIsSelectable(true)
        textDirection = View.TEXT_DIRECTION_LTR
        includeFontPadding = false
        setLineSpacing(0f, 1.17f)
        setPadding(inset, inset, inset, inset)
    }

    init {
        setBackgroundColor(surface)
        isFillViewport = true
        addView(ScrollView(context).apply {
            isNestedScrollingEnabled = true
            addView(output)
        })
    }
}

@Composable
internal fun LogConsole(text: String, modifier: Modifier = Modifier) {
    val styled = remember(text) { consoleText(text) }
    val inset = with(LocalDensity.current) { 8.dp.roundToPx() }
    AndroidView(
        modifier = modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * .56f).dp),
        factory = { ConsoleView(it, inset) },
        update = { view ->
            if (view.tag !== styled) {
                view.output.text = styled
                view.tag = styled
            }
        },
    )
}
