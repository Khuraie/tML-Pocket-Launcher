package app.com.tmlpocket.feature.releases

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeParseException

internal class ReleaseOrder(tag: String, publishedAt: String, indexedDate: String) {
    private val parts = tag.trim().trimStart('v', 'V').split('.').map { it.toIntOrNull() ?: 0 }
    val published = parseDate(publishedAt) ?: parseDate(indexedDate)

    fun compare(other: ReleaseOrder, mode: String): Int {
        if (mode != "name") {
            val a = published
            val b = other.published
            if (a == null && b != null) return 1
            if (b == null && a != null) return -1
            if (a != null && b != null && a != b) return if (mode == "oldest") a.compareTo(b) else b.compareTo(a)
        }
        for (i in 0 until maxOf(parts.size, other.parts.size)) {
            val cmp = (parts.getOrNull(i) ?: 0).compareTo(other.parts.getOrNull(i) ?: 0)
            if (cmp != 0) return if (mode == "oldest") cmp else -cmp
        }
        return 0
    }

    private fun parseDate(value: String): Instant? {
        if (value.isBlank()) return null
        return try {
            if (value.length == 10) LocalDate.parse(value).atStartOfDay().toInstant(ZoneOffset.UTC)
            else Instant.parse(value)
        } catch (_: DateTimeParseException) { null }
    }
}
