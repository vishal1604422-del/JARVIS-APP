package com.vishu.jarvis2

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Self-update from GitHub Releases, plus a small remote.json that changes prompts and skills with no reinstall. */
object Updater {
    const val OWNER = "vishal1604422-del"
    const val REPO = "JARVIS-APP"
    @Volatile var newVersion = 0L
    @Volatile var apkUrl = ""
    @Volatile var notes = ""

    private fun get(u: String): String {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = 20000; c.setRequestProperty("User-Agent", "jarvis-app")
        if (c.responseCode !in 200..299) throw Exception("HTTP " + c.responseCode)
        return c.inputStream.bufferedReader().readText()
    }

    fun current(ctx: Context): Long = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (android.os.Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    } catch (e: Exception) { 0L }

    /** True when a newer APK exists in the latest GitHub release. Call off the main thread. */
    fun check(ctx: Context): Boolean {
        val j = JSONObject(get("https://api.github.com/repos/$OWNER/$REPO/releases/latest"))
        val tag = j.optString("tag_name", ""); val n = Regex("(\\d+)$").find(tag)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val assets = j.optJSONArray("assets") ?: JSONArray()
        var url = ""
        for (i in 0 until assets.length()) { val a = assets.getJSONObject(i); if (a.optString("name").endsWith(".apk")) { url = a.optString("browser_download_url"); break } }
        newVersion = n; apkUrl = url; notes = j.optString("name", "")
        return url.isNotEmpty() && n > current(ctx)
    }

    /** Downloads the APK and hands it to Android's installer (Android always asks you to tap Install once). */
    fun install(ctx: Context, progress: (String) -> Unit) {
        if (apkUrl.isEmpty()) { progress("No update found."); return }
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            progress("Allow installing apps from JARVIS, then tap Update again.")
            Tools.launch(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:" + ctx.packageName))); return
        }
        val f = File(ctx.cacheDir, "update.apk")
        progress("Downloading…")
        val c = URL(apkUrl).openConnection() as HttpURLConnection
        c.connectTimeout = 15000; c.readTimeout = 60000; c.instanceFollowRedirects = true
        c.inputStream.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        val pi = ctx.packageManager.packageInstaller
        val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        pi.openSession(id).use { s ->
            f.inputStream().use { i -> s.openWrite("jarvis", 0, f.length()).use { o -> i.copyTo(o); s.fsync(o) } }
            val pend = PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallReceiver::class.java).setAction("jarvis.INSTALL"), PendingIntent.FLAG_MUTABLE)
            progress("Installing…"); s.commit(pend.intentSender)
        }
    }

    /** remote.json in the repo: {"prompt":"extra rules","skills":[{"name":"good night","steps":"time; battery"}],"notice":"text"} */
    fun remote(ctx: Context) {
        val p = ctx.getSharedPreferences("j", 0)
        if (System.currentTimeMillis() - p.getLong("remote_at", 0) < 6 * 3600 * 1000) return
        val j = JSONObject(get("https://raw.githubusercontent.com/$OWNER/$REPO/main/remote.json"))
        p.edit().putString("remote_prompt", j.optString("prompt", "")).putString("remote_skills", (j.optJSONArray("skills") ?: JSONArray()).toString())
            .putString("remote_notice", j.optString("notice", "")).putLong("remote_at", System.currentTimeMillis()).apply()
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
        if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION") val x = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            if (x != null) c.startActivity(x.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
