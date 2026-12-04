package app.com.tmlpocket.feature.game

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import app.com.tmlpocket.BuildConfig
import app.com.tmlpocket.feature.installation.GameStorage
import app.com.tmlpocket.feature.launcher.LauncherSettings
import app.com.tmlpocket.feature.mods.LegacyTouchMod
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray

/**
 * Optional local Android Discord Rich Presence via Discord's Social SDK AAR.
 * Compiles and runs cleanly as a no-op when `discord_partner_sdk.aar` or `discord.appId` is absent.
 */
object DiscordPresence {
    private const val TAG = "tMLPocketDiscord"
    private const val APP_NAME = "tML Pocket Launcher"
    private const val CALLBACK_INTERVAL_MS = 500L
    private const val LIVE_UPDATE_MIN_INTERVAL_MS = 4000L
    private const val NAMED_MODS = 2
    private const val MAX_NAME_LENGTH = 40
    private const val MAX_FIELD_LENGTH = 128
    private const val FLUSH_ROUNDS = 5
    private const val FLUSH_STEP_MS = 50L
    private const val FLUSH_TIMEOUT_MS = 800L

    private val lifecycleLock = Any()
    private var thread: HandlerThread? = null
    @Volatile private var handler: Handler? = null
    private var stopping = false
    private var defaultDetails = ""
    private var defaultState = ""
    private var details = ""
    private var state = ""
    private var startedAt = 0L
    private var lastLiveUpdateElapsedMs = 0L
    private var pendingDetails: String? = null
    private var pendingState: String? = null
    private var pendingLiveRunnable: Runnable? = null
    @Volatile private var hidden = false

    fun start(activity: Activity, tmlVersion: String?) {
        if (BuildConfig.DISCORD_APP_ID == 0L) return
        synchronized(lifecycleLock) {
            if (handler != null || stopping) return
            if (!LauncherSettings(activity).read().optBoolean("discordPresence", true)) return

            val initClass = runCatching {
                Class.forName("com.discord.socialsdk.DiscordSocialSdkInit")
            }.getOrNull() ?: run {
                Log.i(TAG, "Discord Social SDK AAR is not bundled in this build")
                return
            }
            val linked = runCatching {
                initClass.getMethod("setEngineActivity", Activity::class.java).invoke(null, activity)
            }
            if (linked.isFailure) {
                Log.w(TAG, "Discord Social SDK init failed", linked.exceptionOrNull())
                return
            }

            val appContext = activity.applicationContext
            val versionLabel = tmlVersion?.trim().orEmpty()
            defaultDetails = if (versionLabel.isNotEmpty()) "tModLoader $versionLabel" else "tModLoader"
            details = defaultDetails
            startedAt = System.currentTimeMillis()
            lastLiveUpdateElapsedMs = 0L
            pendingDetails = null
            pendingState = null
            pendingLiveRunnable = null
            hidden = false

            val worker = HandlerThread("tMLPocketDiscord").also { it.start() }
            val h = Handler(worker.looper)
            thread = worker
            handler = h

            h.post {
                if (handler !== h) return@post
                if (!nativeStart(BuildConfig.DISCORD_APP_ID)) {
                    stop()
                    return@post
                }
                if (handler !== h) return@post
                defaultState = formatModsLine(readEnabledMods(appContext))
                state = defaultState
                if (!hidden) {
                    nativeUpdate(
                        APP_NAME,
                        details,
                        state,
                        BuildConfig.DISCORD_LARGE_IMAGE,
                        APP_NAME,
                        startedAt,
                    )
                }
                h.post(object : Runnable {
                    override fun run() {
                        if (handler !== h) return
                        nativeRunCallbacks()
                        if (handler === h) h.postDelayed(this, CALLBACK_INTERVAL_MS)
                    }
                })
            }
        }
    }

    fun show() {
        val h = handler ?: return
        if (!hidden) return
        hidden = false
        h.post {
            if (handler !== h) return@post
            nativeUpdate(
                APP_NAME,
                details,
                state,
                BuildConfig.DISCORD_LARGE_IMAGE,
                APP_NAME,
                startedAt,
            )
        }
    }

    fun hide() {
        val h = handler ?: return
        if (hidden) return
        hidden = true
        h.post {
            if (handler !== h) return@post
            nativeClear()
        }
    }

    /** Updates live gameplay details/state from MobileLauncher.Gameplay (throttled & coalesced on worker thread). */
    fun updateLive(liveDetails: String, liveState: String, resetTimestamp: Boolean = false) {
        val h = handler ?: return
        val cleanDetails = liveDetails.trim().take(MAX_FIELD_LENGTH)
        val cleanState = liveState.trim().take(MAX_FIELD_LENGTH)
        h.post {
            if (handler !== h) return@post
            val nextDetails = cleanDetails.ifEmpty { defaultDetails }
            val nextState = cleanState.ifEmpty { defaultState }
            if (!resetTimestamp && pendingLiveRunnable == null && nextDetails == details && nextState == state) return@post
            val now = SystemClock.elapsedRealtime()
            val remainingMs = if (lastLiveUpdateElapsedMs == 0L) 0L
            else LIVE_UPDATE_MIN_INTERVAL_MS - (now - lastLiveUpdateElapsedMs)
            if (!resetTimestamp && remainingMs > 0L) {
                pendingDetails = nextDetails
                pendingState = nextState
                if (pendingLiveRunnable == null) {
                    val flush = Runnable {
                        if (handler !== h) return@Runnable
                        pendingLiveRunnable = null
                        val flushedDetails = pendingDetails ?: return@Runnable
                        val flushedState = pendingState ?: return@Runnable
                        pendingDetails = null
                        pendingState = null
                        applyLiveUpdate(flushedDetails, flushedState, false, SystemClock.elapsedRealtime())
                    }
                    pendingLiveRunnable = flush
                    h.postDelayed(flush, remainingMs)
                }
                return@post
            }
            pendingLiveRunnable?.let { h.removeCallbacks(it) }
            pendingLiveRunnable = null
            pendingDetails = null
            pendingState = null
            applyLiveUpdate(nextDetails, nextState, resetTimestamp, now)
        }
    }

    private fun applyLiveUpdate(nextDetails: String, nextState: String, resetTimestamp: Boolean, now: Long) {
        if (!resetTimestamp && nextDetails == details && nextState == state) return
        details = nextDetails
        state = nextState
        if (resetTimestamp) startedAt = System.currentTimeMillis()
        lastLiveUpdateElapsedMs = now
        if (!hidden) {
            nativeUpdate(
                APP_NAME,
                details,
                state,
                BuildConfig.DISCORD_LARGE_IMAGE,
                APP_NAME,
                startedAt,
            )
        }
    }

    fun stop(then: () -> Unit = {}) {
        val (h, worker) = synchronized(lifecycleLock) {
            val current = handler ?: return then()
            val currentThread = thread
            handler = null
            thread = null
            stopping = true
            current to currentThread
        }
        h.removeCallbacksAndMessages(null)
        val main = Handler(Looper.getMainLooper())
        val done = AtomicBoolean(false)
        val finish = Runnable { if (done.compareAndSet(false, true)) then() }
        val posted = h.post {
            try {
                pendingLiveRunnable = null
                pendingDetails = null
                pendingState = null
                nativeClear()
                repeat(FLUSH_ROUNDS) {
                    nativeRunCallbacks()
                    SystemClock.sleep(FLUSH_STEP_MS)
                }
            } finally {
                synchronized(lifecycleLock) { stopping = false }
                main.post(finish)
            }
        }
        if (!posted) {
            synchronized(lifecycleLock) { stopping = false }
            main.post(finish)
        } else {
            main.postDelayed(finish, FLUSH_TIMEOUT_MS)
        }
        worker?.quitSafely()
    }

    private fun readEnabledMods(context: Context): List<String> = runCatching {
        val enabledFile = File(GameStorage(context).userData(), "Mods/enabled.json")
        if (!enabledFile.isFile) return@runCatching emptyList()
        val array = JSONArray(enabledFile.readText())
        buildList {
            for (index in 0 until array.length()) {
                val name = array.optString(index).trim()
                if (name.isNotEmpty() && name != LegacyTouchMod.ID) add(name)
            }
        }
    }.getOrDefault(emptyList())

    internal fun formatModsLine(modNames: List<String>): String {
        val shown = modNames.take(NAMED_MODS).map(::shorten)
        val rest = modNames.size - shown.size
        return when {
            shown.isEmpty() -> "No mods"
            rest > 0 -> "${shown.joinToString(", ")} and +$rest more"
            else -> shown.joinToString(" and ")
        }
    }

    private fun shorten(name: String): String =
        if (name.length <= MAX_NAME_LENGTH) name else name.take(MAX_NAME_LENGTH - 1).trimEnd() + "…"

    private external fun nativeStart(applicationId: Long): Boolean
    private external fun nativeUpdate(
        name: String,
        details: String,
        state: String,
        largeImage: String,
        largeText: String,
        startMs: Long,
    )
    private external fun nativeClear()
    private external fun nativeRunCallbacks()
}
