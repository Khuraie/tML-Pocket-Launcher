package app.com.tmlpocket.feature.launcher

import android.content.res.Resources
import app.com.tmlpocket.R
import org.json.JSONObject

internal class LauncherStrings(private val resources: Resources) {
    private fun load(id: Int) =
        resources.openRawResource(id).bufferedReader().use { JSONObject(it.readText()) }

    private val english by lazy { load(R.raw.launcher_en) }
    private val russian by lazy { load(R.raw.launcher_ru) }
    private val spanish by lazy { load(R.raw.launcher_es) }
    private val portuguese by lazy { load(R.raw.launcher_pt) }
    private val fields = Regex("\\{\\w+\\}")
    private class MessageTemplate(val key: String, fields: Regex) {
        val names = fields.findAll(key).map { it.value }.toList()
        val prefix = key.substringBefore('{')
        val pattern = Regex(fields.split(key).joinToString("(.+?)") { Regex.escape(it) })
    }
    private val nativeMessages by lazy {
        val progressMessages = setOf(
            "{source} 请求失败（HTTP {code}），请重试", "正在从 {source} 下载 {release}…",
            "正在下载工坊内容 · {size}", "正在下载 {release} · {size}", "正在读取文件 {current} / {total}…",
            "正在准备字体和音效（{current}/{total}）…", "正在准备音乐（{current}/{total}）…", "正在转换音乐（{current}/{total}）…", "正在转换贴图、字体和音效（{current}/{total}）…"
        )
        english.keys().asSequence().filter { "{detail}" in it || it in progressMessages }
            .map { MessageTemplate(it, fields) }.sortedByDescending { it.prefix.length }.toList()
    }

    fun translate(language: String, source: String): String {
        val catalog = when (language) {
            "zh" -> return source
            "ru" -> russian
            "es" -> spanish
            "pt" -> portuguese
            else -> english
        }
        if (catalog.has(source)) return catalog.getString(source)
        if (english.has(source)) return english.getString(source)
        if (source.any { it in '\u3400'..'\u9fff' }) {
            for (template in nativeMessages) {
                if (!source.startsWith(template.prefix)) continue
                val match = template.pattern.matchEntire(source) ?: continue
                val translated = catalog.optString(template.key, english.getString(template.key))
                return fields.replace(translated) { match.groupValues[template.names.indexOf(it.value) + 1] }
            }
        }
        return source
    }
}
