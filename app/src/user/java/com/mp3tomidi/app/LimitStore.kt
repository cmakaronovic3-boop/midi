package com.mp3tomidi.app

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import java.util.Calendar
import java.util.TimeZone

class LimitReached : Exception("limit")

/** Лимит конвертаций на аккаунт: документ users/{uid} в Firestore. Сутки считаются по UTC. */
object LimitStore {
    const val MAX = 10
    const val LIMIT_MSG = "Лимит исчерпан: 10 конвертаций в день. Приходи завтра."

    fun label(left: Int?): String =
        if (left != null) "Осталось сегодня: $left из $MAX" else "Осталось сегодня: нет связи"

    private val db get() = FirebaseFirestore.getInstance()

    // то же число, которое считают правила: year*10000 + month*100 + day (UTC)
    private fun today(): Long {
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        return c.get(Calendar.YEAR) * 10000L + (c.get(Calendar.MONTH) + 1) * 100L + c.get(Calendar.DAY_OF_MONTH)
    }

    fun errText(e: Exception?): String {
        if (e is LimitReached || e?.cause is LimitReached) return LIMIT_MSG
        if (e is FirebaseFirestoreException) {
            return when (e.code) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                    "Доступ запрещён. Подтверди почту и проверь правила Firestore (см. SETUP.md)"
                FirebaseFirestoreException.Code.UNAVAILABLE -> "Нет подключения к интернету"
                else -> e.message ?: "ошибка базы данных"
            }
        }
        return e?.message ?: "неизвестная ошибка"
    }

    /** Сколько конвертаций осталось сегодня. cb(left, error) */
    fun remaining(uid: String, cb: (Int?, String?) -> Unit) {
        db.collection("users").document(uid).get()
            .addOnSuccessListener { d ->
                val day = d.getLong("day")
                val cnt = d.getLong("count")?.toInt() ?: 0
                val left = if (day != null && day == today()) (MAX - cnt).coerceAtLeast(0) else MAX
                cb(left, null)
            }
            .addOnFailureListener { cb(null, errText(it)) }
    }

    /** Атомарно списывает одну конвертацию. cb(left, error) */
    fun consume(uid: String, email: String, cb: (Int?, String?) -> Unit) {
        val ref = db.collection("users").document(uid)
        db.runTransaction { tx ->
            val d = tx.get(ref)
            val t = today()
            val day = d.getLong("day")
            val used = if (day != null && day == t) (d.getLong("count") ?: 0L) else 0L
            if (used >= MAX) throw LimitReached()
            val data = hashMapOf<String, Any>("day" to t, "count" to (used + 1), "email" to email)
            tx.set(ref, data)
            (MAX - (used + 1)).toInt()
        }
            .addOnSuccessListener { cb(it, null) }
            .addOnFailureListener { cb(null, errText(it)) }
    }
}
