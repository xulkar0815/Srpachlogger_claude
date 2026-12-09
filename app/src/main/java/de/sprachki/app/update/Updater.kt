package de.sprachki.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import de.sprachki.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class UpdateInfo(val versionCode: Int, val versionName: String, val apkUrl: String, val notes: String)

sealed interface UpdateState {
    data object Idle : UpdateState
    data class Available(val info: UpdateInfo) : UpdateState
    data class Downloading(val info: UpdateInfo, val progress: Float) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Sucht unter den GitHub Releases des Repos nach einer neueren Version, lädt die APK und startet die Installation.
 * Die Release-Tags heißen "v<versionCode>" (vergeben von GitHub Actions).
 */
object Updater {
    private const val LATEST_RELEASE = "https://api.github.com/repos/xulkar0815/Srpachlogger_claude/releases/latest"

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    /** Prüft auf eine neuere Version. Fehler (z. B. offline) werden still ignoriert, außer [reportErrors]. */
    suspend fun check(reportErrors: Boolean = false) {
        val info = try {
            fetchLatest()
        } catch (e: Exception) {
            if (reportErrors) _state.value = UpdateState.Failed("Update-Prüfung fehlgeschlagen: ${e.message}")
            return
        }
        _state.value = if (info != null && info.versionCode > BuildConfig.VERSION_CODE) {
            UpdateState.Available(info)
        } else {
            if (reportErrors) UpdateState.Failed("Du hast schon die neueste Version (${BuildConfig.VERSION_NAME}).") else UpdateState.Idle
        }
    }

    fun dismiss() {
        _state.value = UpdateState.Idle
    }

    private suspend fun fetchLatest(): UpdateInfo? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(LATEST_RELEASE)
            .header("Accept", "application/vnd.github+json")
            .build()
        http.newCall(request).execute().use { response ->
            if (response.code == 404) return@withContext null // noch kein Release
            if (!response.isSuccessful) error("HTTP ${response.code}")
            val json = JSONObject(response.body?.string().orEmpty())
            val tag = json.optString("tag_name")
            val code = tag.removePrefix("v").toIntOrNull() ?: return@withContext null
            val assets = json.optJSONArray("assets") ?: return@withContext null
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") } ?: return@withContext null
            UpdateInfo(
                versionCode = code,
                versionName = json.optString("name").ifBlank { tag },
                apkUrl = apk.getString("browser_download_url"),
                notes = json.optString("body"),
            )
        }
    }

    /** Lädt die APK und öffnet den Android-Installationsdialog. */
    suspend fun downloadAndInstall(context: Context, info: UpdateInfo) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            // Einmalig erlauben: "Unbekannte Apps installieren" für Sprachki Mikro.
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        try {
            val file = download(context, info)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            _state.value = UpdateState.Available(info)
        } catch (e: Exception) {
            _state.value = UpdateState.Failed("Download fehlgeschlagen: ${e.message}")
        }
    }

    private suspend fun download(context: Context, info: UpdateInfo): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val target = File(dir, "sprachki-${info.versionCode}.apk")
        http.newCall(Request.Builder().url(info.apkUrl).build()).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            val body = response.body ?: error("leere Antwort")
            val total = body.contentLength().takeIf { it > 0 }
            body.byteStream().use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        _state.value = UpdateState.Downloading(info, total?.let { done.toFloat() / it } ?: 0f)
                    }
                }
            }
        }
        target
    }
}
