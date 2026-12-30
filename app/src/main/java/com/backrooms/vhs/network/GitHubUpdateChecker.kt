package com.backrooms.vhs.network

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.BuildConfig
import org.json.JSONArray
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
    UNAVAILABLE,
    ERROR
}

data class AppUpdateState(
    val status: UpdateCheckStatus = UpdateCheckStatus.IDLE,
    val currentVersion: String = BuildConfig.VERSION_NAME,
    val repo: String = "",
    val isRepoFixed: Boolean = false,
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
 * Usa BuildConfig.GITHUB_REPO (inyectado desde Secrets) como repositorio fijo.
 * Cumple con Google Play Creator Program: no usa REQUEST_INSTALL_PACKAGES;
 * abre la descarga HTTPS oficial del APK en el navegador mediante Intent.ACTION_VIEW.
 */
class GitHubUpdateChecker(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getBuildConfigRepo(): String {
        val raw = BuildConfig.GITHUB_REPO.trim()
        return if (raw.isNotEmpty() && !raw.equals("UNCONFIGURED", ignoreCase = true)) {
            normalizeRepo(raw).orEmpty()
        } else {
            ""
        }
    }

    fun isRepoFixedByBuildConfig(): Boolean = getBuildConfigRepo().isNotEmpty()

    fun getConfiguredRepo(): String {
        val fixed = getBuildConfigRepo()
        if (fixed.isNotEmpty()) return fixed
        return normalizeRepo(prefs.getString(KEY_REPO, null).orEmpty()).orEmpty()
    }

    fun saveRepo(rawInput: String): String {
        val fixed = getBuildConfigRepo()
        if (fixed.isNotEmpty()) return fixed
        val normalized = normalizeRepo(rawInput) ?: ""
        if (normalized.isNotEmpty()) {
            prefs.edit().putString(KEY_REPO, normalized).apply()
        } else {
            prefs.edit().remove(KEY_REPO).apply()
        }
        return normalized
    }

    fun checkForUpdate(repoOverride: String? = null): AppUpdateState {
        val fixed = getBuildConfigRepo()
        val isFixed = fixed.isNotEmpty()
        val repo = if (isFixed) fixed else (normalizeRepo(repoOverride ?: getConfiguredRepo()) ?: "")
        val current = BuildConfig.VERSION_NAME
        if (repo.isEmpty()) {
            return AppUpdateState(
                status = UpdateCheckStatus.UNCONFIGURED,
                currentVersion = current,
                repo = "",
                isRepoFixed = false,
                errorMessage = "Configura GITHUB_REPO o usuario/repositorio"
            )
        }

        val latestResp = fetchJson("https://api.github.com/repos/$repo/releases/latest", current)
        val releaseJson: JSONObject? = when {
            latestResp.code in 200..299 && latestResp.body.isNotBlank() -> {
                try {
                    JSONObject(latestResp.body)
                } catch (_: Throwable) {
                    null
                }
            }
            latestResp.code == 404 -> {
                // Fallback for repositories whose newest release is marked as pre-release
                val listResp = fetchJson("https://api.github.com/repos/$repo/releases?per_page=1", current)
                if (listResp.code in 200..299 && listResp.body.isNotBlank()) {
                    try {
                        val arr = JSONArray(listResp.body)
                        if (arr.length() > 0) arr.optJSONObject(0) else null
                    } catch (_: Throwable) {
                        null
                    }
                } else {
                    null
                }
            }
            latestResp.code == -1 -> {
                return AppUpdateState(
                    status = UpdateCheckStatus.ERROR,
                    currentVersion = current,
                    repo = repo,
                    isRepoFixed = isFixed,
                    errorMessage = "Sin conexión con GitHub"
                )
            }
            else -> {
                return AppUpdateState(
                    status = UpdateCheckStatus.ERROR,
                    currentVersion = current,
                    repo = repo,
                    isRepoFixed = isFixed,
                    errorMessage = "Error de GitHub (HTTP ${latestResp.code})"
                )
            }
        }

        if (releaseJson == null) {
            return AppUpdateState(
                status = UpdateCheckStatus.UNAVAILABLE,
                currentVersion = current,
                repo = repo,
                isRepoFixed = isFixed,
                errorMessage = "Actualizaciones no disponibles en compilación privada"
            )
        }

        val rawTag = releaseJson.optString("tag_name").trim()
        val releaseTitle = releaseJson.optString("name").takeIf { it.isNotBlank() } ?: rawTag
        val extractedVer = extractVersionString(rawTag)
            ?: extractVersionString(releaseTitle)
            ?: rawTag.removePrefix("v").removePrefix("V").trim()
        if (extractedVer.isEmpty()) {
            return AppUpdateState(
                status = UpdateCheckStatus.ERROR,
                currentVersion = current,
                repo = repo,
                isRepoFixed = isFixed,
                errorMessage = "El release no tiene etiqueta de versión"
            )
        }

        val notes = releaseJson.optString("body").trim().takeIf { it.isNotBlank() }?.take(280)
        val htmlUrl = releaseJson.optString("html_url").takeIf { isAllowedGitHubUrl(it) }

        var apkUrl: String? = null
        var apkName: String? = null
        var apkSizeMb: Float? = null
        val assets = releaseJson.optJSONArray("assets")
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
        val newer = isNewerVersion(extractedVer, current)
        return AppUpdateState(
            status = if (newer) UpdateCheckStatus.AVAILABLE else UpdateCheckStatus.UP_TO_DATE,
            currentVersion = current,
            repo = repo,
            isRepoFixed = isFixed,
            latestVersion = extractedVer,
            releaseTitle = releaseTitle,
            releaseNotes = notes,
            downloadUrl = finalUrl,
            apkAssetName = apkName,
            apkSizeMb = apkSizeMb
        )
    }

    private data class HttpResp(val code: Int, val body: String)

    private fun fetchJson(apiUrl: String, currentVersion: String): HttpResp {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 7000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "BackroomsVHS/$currentVersion")
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            HttpResp(code, body)
        } catch (_: Throwable) {
            HttpResp(-1, "")
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        private const val PREFS_NAME = "backrooms_updater"
        private const val KEY_REPO = "github_repo"
        private val REPO_REGEX = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")
        private val VERSION_REGEX = Regex("(\\d+(?:\\.\\d+)+)")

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
                url.startsWith("https://objects.githubusercontent.com/") ||
                url.startsWith("https://release-assets.githubusercontent.com/")
        }

        fun extractVersionString(text: String): String? {
            return VERSION_REGEX.find(text)?.groupValues?.getOrNull(1)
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
            val clean = extractVersionString(ver) ?: ver.trim().removePrefix("v").removePrefix("V")
            return clean.split(".").map { it.toIntOrNull() ?: 0 }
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
