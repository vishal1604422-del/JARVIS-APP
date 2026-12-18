package com.vishu.jarvis2

import android.content.Context

object JarvisPersona {
    @Volatile var assistantName: String = "JARVIS"
    @Volatile var nickName: String = "बॉस"
    @Volatile var styleIndex = 0
    @Volatile var langStyle = "auto"

    private const val PREFS = "jarvis_persona"
    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun style(ctx: Context): String = prefs(ctx).getString("style", "normal") ?: "normal"
    fun setStyle(ctx: Context, value: String) { prefs(ctx).edit().putString("style", value).apply() }

    fun langStyle(ctx: Context): String = prefs(ctx).getString("lang_style", "match") ?: "match"
    fun setLangStyle(ctx: Context, value: String) { prefs(ctx).edit().putString("lang_style", value).apply() }

    fun assistantName(ctx: Context): String = prefs(ctx).getString("assistant_name", "JARVIS") ?: "JARVIS"
    fun setAssistantName(ctx: Context, value: String) {
        prefs(ctx).edit().putString("assistant_name", value.trim().take(30)).apply()
    }

    fun nick(ctx: Context): String = prefs(ctx).getString("nick", "बॉस") ?: "बॉस"
    fun setNick(ctx: Context, value: String) {
        prefs(ctx).edit().putString("nick", value.trim().take(30)).apply()
    }
}
