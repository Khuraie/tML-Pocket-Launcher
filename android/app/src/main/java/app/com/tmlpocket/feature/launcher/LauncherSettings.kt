package app.com.tmlpocket.feature.launcher

import android.content.Context
import app.com.tmlpocket.core.runtime.DotnetRuntime
import android.content.res.Configuration
import app.com.tmlpocket.feature.mods.ModRepository.Companion.strings
import app.com.tmlpocket.feature.installation.GameStorage
import app.com.tmlpocket.feature.patches.PatchRepository
import app.com.tmlpocket.feature.renderers.RendererSelection
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class LauncherSettings(private val context: Context) {
    private val storage = context.getSharedPreferences("launcher-settings", Context.MODE_PRIVATE)

    fun hasAcceptedNotice(): Boolean = storage.getBoolean("first-launch-notice-accepted", false)

    fun acceptNotice(): Boolean =
        hasAcceptedNotice() || storage.edit().putBoolean("first-launch-notice-accepted", true).commit()

    fun takeInitialFileAccessPrompt(): Boolean {
        val key = "initial-file-access-prompt-handled"
        if (storage.getBoolean(key, false)) return false
        return storage.edit().putBoolean(key, true).commit()
    }

    fun read(): JSONObject =
        runCatching { JSONObject(storage.getString("preferences", "{}") ?: "{}") }
            .getOrDefault(JSONObject())
            .also { result ->
                if (result.optString("themeStyle") == "steam") result.put("themeStyle", "tml")
                if (!result.has("themeStyle") || result.optString("themeStyle").isBlank()) {
                    result.put("themeStyle", "tml")
                }
                if (!result.has("liquidVariant") || result.optString("liquidVariant").isBlank()) {
                    result.put("liquidVariant", "regular")
                }
                if (!result.has("liquidLensing")) {
                    result.put("liquidLensing", true)
                }
                result.remove("threadStackMiB")
                result.remove("renderScale")
                result.remove("controlTextureSource")
                val preferences = runCatching { GameStorage(context).instances().preferences() }.getOrNull()
                if (preferences != null) {
                    for (key in INSTANCE_FIELDS) if (preferences.has(key)) result.put(key, preferences.get(key))
                }
                result.put("dotnetRuntime", DotnetRuntime.select(result.optString("dotnetRuntime")).major)
                if (!result.has("performanceProfile")) {
                    result.put("performanceProfile", legacyPerformanceProfile(result))
                }
                if (!result.has("managedMemoryMode")) {
                    result.put("managedMemoryMode", legacyManagedMemoryMode(result))
                }
            }

    fun localizedContext(preferences: JSONObject = read()): Context {
        val language = when (preferences.optString("language")) {
            "zh-CN" -> Locale.SIMPLIFIED_CHINESE
            "en" -> Locale.ENGLISH
            "ru" -> Locale.forLanguageTag("ru")
            else -> when (context.resources.configuration.locales[0].language) {
                "zh" -> Locale.SIMPLIFIED_CHINESE
                "ru" -> Locale.forLanguageTag("ru")
                else -> Locale.ENGLISH
            }
        }
        val configuration = Configuration(context.resources.configuration).apply { setLocale(language) }
        return context.createConfigurationContext(configuration)
    }

    fun save(patch: JSONObject): JSONObject {
        val result = read()
        for (key in patch.keys()) {
            val value = patch.get(key)
            when (key) {
                "controlTextureSource" -> require(value in listOf("drawn", "pe"))
                "dotnetRuntime" -> require(DotnetRuntime.supported.any { it.major == value })
                "cpuScheduling" -> require(value in listOf("system", "performance"))
                "performanceProfile" -> require(value in PERFORMANCE_PROFILES)
                "language" -> require(value in listOf("system", "zh-CN", "en", "ru"))
                "theme" -> require(value in listOf("dark", "light", "system", "tml"))
                "themeStyle" -> require(value in listOf("default", "tml", "liquid"))
                "liquidVariant" -> require(value in listOf("regular", "clear"))
                "liquidLensing" -> require(value is Boolean)
                "liquidTint" -> require(value is String && (value.isEmpty() || Regex("^#[0-9a-fA-F]{6}$").matches(value)))
                "liquidBlur" -> require(value is Int && value in 0..32)
                "liquidHighlight", "liquidTransparency", "liquidRefraction", "liquidDispersion" -> require(value is Int && value in 0..100)
                "orientation" -> require(value in listOf("landscape", "portrait"))
                "motion",
                "glassEffects",
                "touchEnabled",
                "wifiOnly",
                "highRefreshRate",
                "vulkanDiagnostics",
                "glesDiscardTargets",
                "textureMemorySaving",
                "textureOriginalsOnDisk",
                "fixed1080p",
                "adpfEnabled",
                "swappyEnabled",
                "discordPresence",
                "autoBackup" -> require(value is Boolean)
                "glass" -> require(value is Number && value.toInt() in 25..50)
                "touchOpacity" -> require(value is Number && value.toInt() in 20..100)
                "rendererPlugin" -> require(value is String && RendererSelection.isValidIdentity(value))
                "renderResolutionPercent" -> require(value is Int && value in listOf(60, 75, 100))
                "managedMemoryMode" -> require(value in listOf("default", "balanced", "aggressive"))
                "background" -> require(value in listOf("none", "diy", "custom", "video"))
                "backgroundTint" ->
                    require(value is String && Regex("^#[0-9a-fA-F]{6}$").matches(value))
                "quickTools" ->
                    require(
                        value is JSONArray &&
                            value.length() == 4 &&
                            value.strings().toSet().size == 4 &&
                            value.strings().all {
                                it in
                                    setOf(
                                        "mods",
                                        "browse",
                                        "packs",
                                        "patches",
                                        "controls",
                                        "storage",
                                        "tasks",
                                        "accounts",
                                        "logs",
                                        "activity",
                                    )
                            }
                    )
                "launchArguments" -> {
                    require(value is JSONArray)
                    PatchRepository.validateArguments(value.strings())
                }
                else -> error("不支持的设置项：$key")
            }
            result.put(key, value)
            if (key == "performanceProfile") {
                result.put("cpuScheduling", if (value == "high" || value == "max") "performance" else "system")
            } else if (key == "cpuScheduling" && !patch.has("performanceProfile")) {
                result.put("performanceProfile", if (value == "performance") "high" else "balanced")
            }
        }
        if (INSTANCE_FIELDS.any { patch.has(it) }) {
            val instances = GameStorage(context).instances()
            val scoped = instances.preferences()
            if ((patch.has("textureMemorySaving") || patch.has("rendererPlugin")) && !scoped.has("managedMemoryMode")) {
                scoped.put("managedMemoryMode", result.getString("managedMemoryMode"))
            }
            for (key in INSTANCE_FIELDS) if (patch.has(key)) scoped.put(key, patch.get(key))
            if (patch.has("performanceProfile")) {
                scoped.put("cpuScheduling", result.getString("cpuScheduling"))
            } else if (patch.has("cpuScheduling")) {
                scoped.put("performanceProfile", result.getString("performanceProfile"))
            }
            instances.savePreferences(scoped)
        }
        val global = runCatching { JSONObject(storage.getString("preferences", "{}") ?: "{}") }.getOrDefault(JSONObject())
        for (key in patch.keys()) if (key !in INSTANCE_FIELDS) global.put(key, patch.get(key))
        storage.edit().putString("preferences", global.toString()).apply()
        return result
    }

    companion object {
        val PERFORMANCE_PROFILES = listOf("power-saving", "balanced", "high", "max")

        private fun legacyPerformanceProfile(preferences: JSONObject) =
            if (preferences.optString("cpuScheduling") == "performance") "high" else "balanced"

        private fun legacyManagedMemoryMode(preferences: JSONObject) =
            if (preferences.optBoolean("textureMemorySaving") &&
                preferences.optString("rendererPlugin", "native") in setOf("native", "vulkan"))
                "aggressive" else "default"

        val INSTANCE_FIELDS = setOf(
            "rendererPlugin", "renderResolutionPercent", "fixed1080p", "highRefreshRate", "vulkanDiagnostics",
            "glesDiscardTargets", "textureMemorySaving", "textureOriginalsOnDisk", "managedMemoryMode",
            "dotnetRuntime", "cpuScheduling", "performanceProfile", "adpfEnabled", "swappyEnabled",
            "launchArguments", "autoBackup", "controlTextureSource",
        )
    }
}
