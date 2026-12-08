package app.com.tmlpocket.feature.patches

import org.json.JSONArray
import org.json.JSONObject

/** A feature owns its schema. Only declared, typed values can reach the game. */
internal object PatchOptions {
    private fun integer(value: Any?): Int? =
        (value as? Number)?.takeIf { it.toDouble() == it.toInt().toDouble() }?.toInt()

    fun validate(schema: JSONArray, supplied: JSONObject = JSONObject()): JSONObject {
        require(schema.length() <= 32) { "Too many patch settings" }
        val result = JSONObject()
        for (i in 0 until schema.length()) {
            val field = schema.getJSONObject(i)
            val key = field.getString("key")
            require(key.matches(Regex("[A-Za-z][A-Za-z0-9_]{0,63}")) && !result.has(key)) { "Invalid or duplicate setting key" }
            require(field.getString("label").length in 1..120) { "Invalid setting label" }
            val default = field.get("default")
            val value = if (supplied.has(key)) supplied.get(key) else default
            val valid = when (field.getString("type")) {
                "boolean" -> default is Boolean && value is Boolean
                "integer" -> {
                    val min = requireNotNull(integer(field.get("min")))
                    val max = requireNotNull(integer(field.get("max")))
                    listOf(default, value).all { integer(it)?.let { n -> n in min..max } == true }
                }
                "choice" -> {
                    val choices = field.getJSONArray("choices")
                    require(choices.length() in 1..32)
                    val options = (0 until choices.length()).map { choices.get(it) }
                    options.all { it is String && it.length in 1..120 } && options.distinct().size == options.size &&
                        default in options && value in options
                }
                else -> false
            }
            require(valid) { "Invalid value or definition for $key" }
            result.put(key, value)
        }
        require(supplied.keys().asSequence().all(result::has)) { "Unknown patch setting" }
        return result
    }
}
