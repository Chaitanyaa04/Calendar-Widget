package app.calwidget

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfoFlags
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

// Checks GitHub for a newer build, downloads it with Android's DownloadManager and hands it to the system installer.
object Updater {
    private const val API = "https://api.github.com/repos/Chaitanyaa04/Calendar-Widget/releases/latest"
    private const val PREFIX = "CalWidget-update"

    @Suppress("DEPRECATION")
    fun installed(c: Context): Long = if (Build.VERSION.SDK_INT >= 33) {
        c.packageManager.getPackageInfo(c.packageName, PackageInfoFlags.of(0)).longVersionCode
    } else {
        c.packageManager.getPackageInfo(c.packageName, 0).versionCode.toLong()
    }

    private fun allowedUrl(s: String): Boolean {
        val u = try { Uri.parse(s) } catch (_: Exception) { return false }
        val host = u.host ?: return false
        val path = u.path.orEmpty()
        return u.scheme.equals("https", true) && (
            (host.equals("github.com", true) && path.startsWith("/Chaitanyaa04/Calendar-Widget/releases/")) ||
                host.equals("objects.githubusercontent.com", true)
            )
    }

    fun latest(c: Context): Long = Prefs(c).l("upv")
    fun available(c: Context): Boolean = latest(c) > installed(c) && allowedUrl(Prefs(c).s("upurl"))
    fun due(c: Context): Boolean = System.currentTimeMillis() - Prefs(c).l("upchk") > 6 * 3600_000L

    // result: 1 = newer build exists, 0 = up to date, -1 = couldn't check
    fun check(c: Context, done: (Int) -> Unit) {
        Thread {
            var r = -1
            var conn: HttpURLConnection? = null
            try {
                conn = URL(API).openConnection() as HttpURLConnection
                val u = conn!!
                u.connectTimeout = 8000; u.readTimeout = 8000
                if (u.responseCode != HttpURLConnection.HTTP_OK) throw Exception("HTTP ${u.responseCode}")
                val body = u.inputStream.bufferedReader().use { it.readText() }
                if (body.length > 1000000) throw Exception("Release response too large")
                val j = JSONObject(body)
                val tag = j.getString("tag_name").removePrefix("v").toLong()
                val assets = j.getJSONArray("assets")
                var url = ""
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val candidate = a.optString("browser_download_url", "")
                    if (a.optString("name", "").endsWith(".apk", true) && allowedUrl(candidate)) {
                        url = candidate
                        break
                    }
                }
                val p = Prefs(c)
                p.putL("upv", tag); p.putS("upurl", url); p.putL("upchk", System.currentTimeMillis())
                r = if (tag > installed(c) && url.isNotEmpty()) 1 else 0
            } catch (_: Exception) {} finally {
                conn?.disconnect()
            }
            Handler(Looper.getMainLooper()).post { done(r) }
        }.start()
    }

    private fun dir(c: Context) = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
    private fun wipe(c: Context) { dir(c)?.listFiles()?.filter { it.name.startsWith(PREFIX) }?.forEach { it.delete() } }

    // Removes the downloaded installer once that version is installed.
    fun cleanup(c: Context) {
        val ver = Prefs(c).l("dlver")
        if (ver > 0 && installed(c) >= ver) wipe(c)
    }

    fun download(c: Context): Long {
        val url = Prefs(c).s("upurl")
        if (!allowedUrl(url)) return -1L
        wipe(c)
        val p = Prefs(c); p.putL("dlver", p.l("upv"))
        val req = DownloadManager.Request(Uri.parse(url)).setTitle("Calendar Widget update").setDescription("Build ${p.l("upv")}")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(c, Environment.DIRECTORY_DOWNLOADS, "$PREFIX-${p.l("upv")}.apk")
        return (c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(req)
    }

    fun install(c: Context, id: Long) {
        if (id < 0) return
        val uri = (c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).getUriForDownloadedFile(id) ?: return
        c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
