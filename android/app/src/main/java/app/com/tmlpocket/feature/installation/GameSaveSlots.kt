package app.com.tmlpocket.feature.installation

import android.util.Log
import java.io.File
import java.io.InputStream
import org.json.JSONArray
import org.json.JSONObject

/** Per-instance slots. backupRoot is the dedicated slot directory for this instance. */
internal class GameSaveSlots(userData: File, backupRoot: File = File(userData, ".game-save-slots")) {
    private val repository = SaveBackupRepository(userData, backupRoot)

    fun list(): JSONObject = access { state -> state.list() }

    fun setAuto(enabled: Boolean): Unit = access { state ->
        if (state.enabled != enabled) update(state) { this.enabled = enabled }
    }

    fun automatic(reason: String): Unit = access { state ->
        checkBackup(reason in AUTO_REASONS) { "自动存档原因无效。" }
        if (state.enabled && hasSaves()) {
            val slot = state.nextAuto
            update(state) {
                entries[slot] = entry(slot, reason, create())
                nextAuto = if (slot == "auto1") "auto2" else "auto1"
            }
        }
    }

    fun create(slot: String, expectedId: String) = writeManual(slot, expectedId, "manual") { create() }

    /** The caller owns input. Stale slot selections are rejected before reading it. */
    fun importArchive(slot: String, expectedId: String, input: InputStream) =
        writeManual(slot, expectedId, "import") { importStream(input) }

    private fun writeManual(
        slot: String, expectedId: String, reason: String, archive: SaveBackupRepository.SlotStorage.() -> JSONObject
    ): Unit = access { state ->
        checkBackup(slot in MANUAL) { "请选择手动存档槽。" }
        state.match(slot, expectedId)
        update(state) { entries[slot] = entry(slot, reason, archive()) }
    }

    fun restore(slot: String, expectedId: String) = access { state ->
        state.matchOccupied(slot, expectedId)
        restore(expectedId)
    }

    fun delete(slot: String, expectedId: String) = access { state ->
        state.matchOccupied(slot, expectedId)
        update(state) { entries.remove(slot) }
    }

    private fun <T> access(action: SaveBackupRepository.SlotStorage.(State) -> T): T = repository.withSlots {
        val state = State(readIndex())
        collect(state.ids())
        action(state)
    }

    private fun entry(slot: String, reason: String, metadata: JSONObject): JSONObject {
        return JSONObject().put("slot", slot).put("id", metadata.getString("id"))
            .put("created", metadata.getLong("created")).put("reason", reason)
    }

    private fun SaveBackupRepository.SlotStorage.update(state: State, mutate: State.() -> Unit) {
        try {
            state.mutate()
            commit(state.index())
        } catch (failure: Throwable) {
            try {
                collect(State(readIndex()).ids())
            } catch (cleanup: Throwable) {
                failure.addSuppressed(cleanup)
            }
            throw failure
        }
        // The index has already switched. An interrupted or failed cleanup is retried
        // before any subsequent operation and must not turn a committed edit into a failure.
        try {
            collect(state.ids())
        } catch (cleanup: Exception) {
            Log.w("GameSaveSlots", "下次访问存档槽时将继续清理。", cleanup)
        }
    }

    private class State(index: JSONObject?) {
        var enabled = true
        var nextAuto = "auto1"
        val entries = mutableMapOf<String, JSONObject>()

        init {
            if (index != null) {
                checkBackup(index.getInt("version") == 1 && index.get("enabled") is Boolean) { "存档槽索引无效。" }
                enabled = index.getBoolean("enabled")
                nextAuto = index.getString("nextAuto")
                checkBackup(nextAuto in AUTO) { "自动存档轮换记录无效。" }
                val slots = index.getJSONArray("slots")
                checkBackup(slots.length() <= ORDER.size) { "存档槽数量无效。" }
                for (i in 0 until slots.length()) {
                    val entry = slots.getJSONObject(i)
                    val slot = entry.getString("slot")
                    val reason = entry.getString("reason")
                    checkBackup(slot in ORDER && slot !in entries && entry.getLong("created") >= 0 &&
                        (if (slot in AUTO) reason in AUTO_REASONS else reason == "manual" || reason == "import")) { "存档槽记录无效。" }
                    entries[slot] = entry
                }
                checkBackup(ids().size == entries.size) { "存档槽包含重复编号。" }
            }
        }

        fun ids(): Set<String> = entries.values.mapTo(HashSet()) { it.getString("id") }

        fun list(): JSONObject = JSONObject().put("enabled", enabled)
            .put("slots", JSONArray(ORDER.mapNotNull(entries::get)))

        fun index(): JSONObject = list().put("version", 1).put("nextAuto", nextAuto)

        fun match(slot: String, expectedId: String) {
            checkBackup(slot in ORDER && entries[slot]?.getString("id").orEmpty() == expectedId) { "存档槽已变化，请刷新后重试。" }
        }

        fun matchOccupied(slot: String, expectedId: String) {
            match(slot, expectedId)
            checkBackup(expectedId.isNotEmpty()) { "存档槽为空。" }
        }
    }

    private companion object {
        val AUTO = listOf("auto1", "auto2")
        val MANUAL = listOf("manual1", "manual2")
        val ORDER = AUTO + MANUAL
        val AUTO_REASONS = setOf("enter", "exit")
    }
}
