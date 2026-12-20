package com.mp3tomidi.app

import android.content.Context
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.firebase.auth.FirebaseAuth

/** Обычная версия: нужен вход через Firebase. */
object Access {
    const val isAdmin = false

    fun uid(): String? = FirebaseAuth.getInstance().currentUser?.uid
    fun email(): String = FirebaseAuth.getInstance().currentUser?.email ?: ""

    fun signOut(ctx: Context) {
        FirebaseAuth.getInstance().signOut()
        try {
            GoogleSignIn.getClient(ctx, GoogleSignInOptions.DEFAULT_SIGN_IN).signOut()
        } catch (_: Throwable) {}
    }
}
