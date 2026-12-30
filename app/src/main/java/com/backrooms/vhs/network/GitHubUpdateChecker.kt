package com.backrooms.vhs.network

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.BuildConfig
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

enum class UpdateCheckStatus {
    IDLE,
    UNCONFIGURED,
    CHECKING,
    UP_TO_DATE,
    AVAILABLE,
    ERROR
}

data class AppUpdateState(
    val status: UpdateCheckStatus = UpdateCheckStatus.IDLE,
    val currentVersion: String = BuildConfig.VERSION_NAME,
    val repo: String = "",
    val latestVersion: String? = null,
    val releaseTitle: String? = null,
    val releaseNotes: String? = null,
    val downloadUrl: String? = null,
    val apkAssetName: String? = null,
    val apkSizeMb: Float? = null,
    val errorMessage: String? = null
)

/**
 * Verificador de actualizaciones contra GitHub Releases (sin permisos extra).
 * Cumple con Google Play Creator Program: no usa REQUEST_INSTALL_PACKAGES;
 * abre la URL HTTPS oficial de GitHub en el navegador del dispositivo mediante Intent.ACTION_VIEW.
 */
class GitHubUpdateChecker(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getConfiguredRepo(): String {
        val saved = prefs.getString(KEY_REPO, null)?.trim().orEmpty()
        if (saved.isNotEmpty()) return saved
        val envRepo = try {
            val field = BuildConfig::class.java.getField("GITHUB_REPO")
            (field.get(null) as? String)?.trim().orEmpty()
        } catch (_: Throwable) {
            ""
        }
        return if (envRepo.isNotEmpty() && !envRepo.equals("UNCONFIGURED", ignoreCase = true)) {
            normalizeRepo(envRepo) ?: ""
        } else {
            ""
        }
    }

    fun saveRepo(rawInput: String): String {
        val normalized = normalizeRepo(rawInput) ?: ""
        if (normalized.isNotEmpty()) {
            prefs.edit().putString(KEY_REPO, normalized).apply()
        } else {
            prefs.edit().remove(KEY_REPO).apply()
        }
        return normalized
    }

    fun checkForUpdate(repoOverride: String? = null): AppUpdateState {
        val repo = normalizeRepo(repoOverride ?: getConfiguredRepo()) ?: ""
        val current = BuildConfig.VERSION_NAME
        if (repo.isEmpty()) {
            return AppUpdateState(
                status = UpdateCheckStatus.UNCONFIGURED,
                currentVersion = current,
                repo = "",
                errorMessage = "Configura usuario/repositorio de GitHub"
            )
        }

        val apiUrl = "https://api.github.com/repos/$repo/releases/latest"
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 7000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "BackroomsVHS/$current")
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (code == 404) {
                return AppUpdateState(
                    status = UpdateCheckStatus.ERROR,
                    currentVersion = current,
                    repo = repo,
                    errorMessage = "No hay Releases publicados o el repo es privado"
                )
            }
            if (code !in 200..299) {
                return AppUpdateState(
                    status = UpdateCheckStatus.ERROR,
                    currentVersion = current,
                    repo = repo,
                    errorMessage = "Error de GitHub (HTTP $code)"
                )
            }

            val json = JSONObject(body)
            val rawTag = json.optString("tag_name").trim()
            val latestVer = rawTag.removePrefix("v").removePrefix("V").trim()
            if (latestVer.isEmpty()) {
                return AppUpdateState(
                    status = UpdateCheckStatus.ERROR,
                    currentVersion = current,
                    repo = repo,
                    errorMessage = "El release no tiene etiqueta de versión"
                )
            }

            val releaseTitle = json.optString("name").takeIf { it.isNotBlank() } ?: rawTag
            val notes = json.optString("body").trim().takeIf { it.isNotBlank() }?.take(280)
            val htmlUrl = json.optString("html_url").takeIf { isAllowedGitHubUrl(it) }

            var apkUrl: String? = null
            var apkName: String? = null
            var apkSizeMb: Float? = null
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    val dl = asset.optString("browser_download_url")
                    if (name.lowercase(Locale.ROOT).endsWith(".apk") && isAllowedGitHubUrl(dl)) {
                        apkUrl = dl
                        apkName = name
                        val sizeBytes = asset.optLong("size", 0L)
                        if (sizeBytes > 0L) {
                            apkSizeMb = sizeBytes / (1024f * 1024f)
                        }
                        break
                    }
                }
            }

            val finalUrl = apkUrl ?: htmlUrl
            val newer = isNewerVersion(latestVer, current)
            AppUpdateState(
                status = if (newer) UpdateCheckStatus.AVAILABLE else UpdateCheckStatus.UP_TO_DATE,
                currentVersion = current,
                repo = repo,
                latestVersion = latestVer,
                releaseTitle = releaseTitle,
                releaseNotes = notes,
                downloadUrl = finalUrl,
                apkAssetName = apkName,
                apkSizeMb = apkSizeMb
            )
        } catch (e: Exception) {
            AppUpdateState(
                status = UpdateCheckStatus.ERROR,
                currentVersion = current,
                repo = repo,
                errorMessage = "Sin conexión con GitHub"
            )
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        private const val PREFS_NAME = "backrooms_updater"
        private const val KEY_REPO = "github_repo"
        private val REPO_REGEX = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")

        fun normalizeRepo(raw: String): String? {
            var s = raw.trim()
            if (s.isEmpty() || s.equals("UNCONFIGURED", ignoreCase = true)) return null
            s = s.removePrefix("https://github.com/")
                .removePrefix("http://github.com/")
                .removePrefix("github.com/")
                .removeSuffix("/")
                .removeSuffix(".git")
            val parts = s.split("/").filter { it.isNotBlank() }
            if (parts.size < 2) return null
            val candidate = "${parts[0]}/${parts[1]}"
            return if (REPO_REGEX.matches(candidate)) candidate else null
        }

        fun isAllowedGitHubUrl(url: String?): Boolean {
            if (url.isNullOrBlank()) return false
            return url.startsWith("https://github.com/") ||
                url.startsWith("https://objects.githubusercontent.com/")
        }

        fun isNewerVersion(remote: String, current: String): Boolean {
            val r = parseVersionParts(remote)
            val c = parseVersionParts(current)
            val len = maxOf(r.size, c.size)
            for (i in 0 until len) {
                val rv = r.getOrElse(i) { 0 }
                val cv = c.getOrElse(i) { 0 }
                if (rv != cv) return rv > cv
            }
            return false
        }

        private fun parseVersionParts(ver: String): List<Int> {
            return ver.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore("-")
                .split(".")
                .map { it.toIntOrNull() ?: 0 }
        }

        fun openDownloadInBrowser(context: Context, url: String?): Boolean {
            if (!isAllowedGitHubUrl(url)) return false
            return try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            } catch (_: Throwable) {
                false
            }
        }
    }
}
