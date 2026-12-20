package com.mp3tomidi.app

import android.content.Context
import android.util.Base64
import android.util.Patterns
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Обычная версия: аккаунты хранятся на устройстве (почта + пароль), без внешних сервисов. */
object Access {
    const val isAdmin = false

    private fun p() = Store.prefs("auth")

    fun uid(): String? = p().getString("session", null)
    fun email(): String = uid() ?: ""

    fun signOut(ctx: Context) {
        p().edit().remove("session").apply()
    }

    private fun hash(pass: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pass.toCharArray(), salt, 20000, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)

    /** Возвращает текст ошибки или null при успехе (и сразу входит в аккаунт). */
    fun register(emailRaw: String, pass: String): String? {
        val e = emailRaw.trim().lowercase()
        if (!Patterns.EMAIL_ADDRESS.matcher(e).matches()) return "Неверный формат почты"
        if (pass.length < 6) return "Пароль минимум 6 символов"
        if (p().contains("acc_$e")) return "Эта почта уже зарегистрирована"
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        p().edit().putString("acc_$e", b64(salt) + ":" + b64(hash(pass, salt))).putString("session", e).apply()
        return null
    }

    /** Возвращает текст ошибки или null при успехе. */
    fun login(emailRaw: String, pass: String): String? {
        val e = emailRaw.trim().lowercase()
        val rec = p().getString("acc_$e", null) ?: return "Неверная почта или пароль"
        val parts = rec.split(":")
        if (parts.size != 2) return "Неверная почта или пароль"
        val salt = Base64.decode(parts[0], Base64.NO_WRAP)
        val want = Base64.decode(parts[1], Base64.NO_WRAP)
        val got = hash(pass, salt)
        if (!java.security.MessageDigest.isEqual(want, got)) return "Неверная почта или пароль"
        p().edit().putString("session", e).apply()
        return null
    }
}
