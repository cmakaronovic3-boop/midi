package com.mp3tomidi.app

import java.util.Calendar
import java.util.TimeZone

/** Лимит конвертаций на аккаунт хранится на устройстве. Сутки считаются по UTC. */
object LimitStore {
    const val MAX = 10
    const val LIMIT_MSG = "Лимит исчерпан: 10 конвертаций в день. Приходи завтра."

    fun label(left: Int?): String =
        if (left != null) "Осталось сегодня: $left из $MAX" else "Осталось сегодня: ошибка"

    private fun p() = Store.prefs("limits")

    private fun today(): Long {
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        return c.get(Calendar.YEAR) * 10000L + (c.get(Calendar.MONTH) + 1) * 100L + c.get(Calendar.DAY_OF_MONTH)
    }

    private fun used(uid: String): Int {
        val p = p()
        return if (p.getLong("${uid}_day", 0L) == today()) p.getInt("${uid}_count", 0) else 0
    }

    fun remaining(uid: String, cb: (Int?, String?) -> Unit) = cb((MAX - used(uid)).coerceAtLeast(0), null)

    fun consume(uid: String, email: String, cb: (Int?, String?) -> Unit) {
        val u = used(uid)
        if (u >= MAX) {
            cb(null, LIMIT_MSG)
            return
        }
        p().edit().putLong("${uid}_day", today()).putInt("${uid}_count", u + 1).apply()
        cb(MAX - (u + 1), null)
    }
}
