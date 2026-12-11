package app.com.tmlpocket.feature.game

import android.os.Handler
import android.os.Looper
import android.util.Log
import app.com.tmlpocket.core.platform.AndroidBridge
import app.com.tmlpocket.core.platform.NativeCoreClr
import app.com.tmlpocket.feature.installation.GameSaveSlots
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import org.json.JSONObject

/** The running game's data directory is pinned at launch, independently of launcher selection. */
internal object GameBackupRuntime {
    private class Session(val slots: GameSaveSlots) {
        val token = UUID.randomUUID().toString()
        @Volatile var available = false
    }
    private class Pending(val session: Session, val command: Int, val slot: String, val expectedId: String,
                          val finish: (Result<JSONObject>) -> Unit)

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var session: Session? = null
    private var pending: Pending? = null

    fun attach(userData: File) {
        session = Session(GameSaveSlots(userData))
    }

    fun request(activity: GameHostActivity, action: String, params: JSONObject, reply: (Result<JSONObject>) -> Unit) {
        val finish: (Result<JSONObject>) -> Unit = { result ->
            main.post { if (!activity.isFinishing && !activity.isDestroyed) reply(result) }
        }
        worker.execute {
            try {
                val current = checkNotNull(session) { "游戏存档尚未就绪，请稍后刷新。" }
                if (action !in listOf("list", "setAuto")) {
                    check(params.getString("context") == current.token) { "游戏实例已切换，请刷新。" }
                }
                when (action) {
                    "list" -> finish(Result.success(current.slots.list().put("context", current.token).put("available", current.available)))
                    "setAuto" -> { current.slots.setAuto(params.getBoolean("enabled")); finish(Result.success(JSONObject())) }
                    "import" -> {
                        val uri = activity.selectBackupDocument() ?: error("已取消导入。")
                        check(current === session) { "游戏实例已切换，请刷新。" }
                        val input = activity.contentResolver.openInputStream(uri) ?: error("无法打开所选备份文件。")
                        input.use { current.slots.importArchive(params.getString("slot"), params.getString("expectedId"), it) }
                        finish(Result.success(JSONObject()))
                    }
                    "delete" -> { current.slots.delete(params.getString("slot"), params.getString("expectedId")); finish(Result.success(JSONObject())) }
                    "create", "restore" -> {
                        val command = if (action == "create") 1 else 2
                        val operation = Pending(current, command, params.getString("slot"), params.getString("expectedId"), finish)
                        synchronized(this) {
                            check(current.available) { "请在本地世界或标题界面操作。" }
                            check(pending == null) { "正在处理上一次存档操作。" }
                            check(NativeCoreClr.nativeChangeBackupCommand(0, command)) { "游戏正在处理存档，请稍后再试。" }
                            pending = operation
                        }
                        // Cancel only commands still in the mailbox. An accepted world save can take minutes.
                        main.postDelayed({ synchronized(this) {
                            if (pending === operation && NativeCoreClr.nativeChangeBackupCommand(command, 0)) {
                                pending = null
                                finish(Result.failure(IllegalStateException("游戏尚未响应，操作已取消。")))
                            }
                        } }, 10_000L)
                    }
                    else -> error("未知存档操作")
                }
            } catch (failure: Exception) { finish(Result.failure(failure)) }
        }
    }

    /** Called synchronously at the managed game's safe points. The game resumes only after disk commit. */
    fun onGameEvent(event: Int): Int {
        val current = session ?: return -1
        try {
            when (event) {
                1 -> { current.available = true; current.slots.automatic("enter") }
                2 -> current.slots.automatic("exit")
                3, 4, 5 -> {
                    val operation = synchronized(this) { pending } ?: return -1
                    val result = runCatching {
                        check(operation.session === current) { "游戏实例已更改。" }
                        when {
                            event == 3 && operation.command == 1 -> current.slots.create(operation.slot, operation.expectedId)
                            event == 4 && operation.command == 2 -> current.slots.restore(operation.slot, operation.expectedId)
                            else -> error("游戏未能安全完成存档操作，请刷新后重试。")
                        }
                        JSONObject()
                    }
                    synchronized(this) { if (pending === operation) pending = null }
                    operation.finish(result)
                    return if (result.isSuccess) 0 else -1
                }
                6 -> error("游戏未完成保存，本次自动备份已跳过。")
                7 -> current.available = true
                8 -> current.available = false
                else -> return -1
            }
            return 0
        } catch (failure: Exception) {
            Log.e("GameSaveSlots", "Save event $event failed", failure)
            AndroidBridge.showToast(failure.message ?: "存档备份失败。", 1)
            return -1
        }
    }
}
