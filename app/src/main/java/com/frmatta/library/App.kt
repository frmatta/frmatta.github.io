package com.frmatta.library

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        applyNight(this)
    }

    companion object {
        fun isNight(ctx: Context): Boolean =
            ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).getBoolean("night", false)

        fun setNight(ctx: Context, on: Boolean) {
            ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putBoolean("night", on).apply()
            applyNight(ctx)
        }

        private fun applyNight(ctx: Context) = AppCompatDelegate.setDefaultNightMode(
            if (isNight(ctx)) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
        )
    }
}
