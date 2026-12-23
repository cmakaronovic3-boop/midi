package com.mp3tomidi.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.widget.Button
import android.widget.EditText

object Ui {
    fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    private var cached: Typeface? = null

    /** Точечный шрифт для всех букв, цифр и символов. */
    fun dots(ctx: Context): Typeface =
        cached ?: Typeface.createFromAsset(ctx.assets, "dots.ttf").also { cached = it }

    private fun frame(ctx: Context) = GradientDrawable().apply {
        setColor(Color.BLACK)
        setStroke(dp(ctx, 2), Color.WHITE)
        cornerRadius = dp(ctx, 10).toFloat()
    }

    fun button(ctx: Context, label: String, onClick: () -> Unit): Button {
        return Button(ctx).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            typeface = dots(ctx)
            textSize = 22f
            background = frame(ctx)
            setOnClickListener { onClick() }
        }
    }

    fun input(ctx: Context, hintText: String, password: Boolean): EditText {
        return EditText(ctx).apply {
            hint = hintText
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            typeface = dots(ctx)
            textSize = 22f
            background = frame(ctx)
            setPadding(dp(ctx, 16), dp(ctx, 12), dp(ctx, 16), dp(ctx, 12))
            inputType = if (password) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            }
        }
    }
}
