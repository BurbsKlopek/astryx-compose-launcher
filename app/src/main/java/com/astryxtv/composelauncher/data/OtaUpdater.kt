package com.astryxtv.composelauncher.data

import com.astryxtv.composelauncher.model.GITHUB_REPO
import com.astryxtv.composelauncher.model.ReleaseInfo
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

sealed interface UpdateCheckOutcome {
    data class UpToDate(val current: String, val latest: String? = null) : UpdateCheckOutcome
    data class Available(val release: ReleaseInfo) : UpdateCheckOutcome
    data class Error(val message: String) : UpdateCheckOutcome
}

object OtaUpdater {
    private const val RELEASES_API_URL = "https://api.github.com/repos/$GITHUB_REPO/releases/latest"
    private const val MAX_APK_BYTES = 120L * 1024L * 1024L

    fun formatMb(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1024.0 * 1024.0))

    private data class Semver(val major: Int, val minor: Int, val patch: Int, val preRelease: Boolean)

    private fun parseSemver(v: String): Semver {
        val clean = v.trim().trimStart('v', 'V')
        val withoutBuild = clean.substringBefore('+')
        val hasPre = withoutBuild.contains('-')
        val core = withoutBuild.substringBefore('-')
        val parts = core.split('.')
        return Semver(
            major = parts.getOrNull(0)?.toIntOrNull() ?: 0,
            minor = parts.getOrNull(1)?.toIntOrNull() ?: 0,
            patch = parts.getOrNull(2)?.toIntOrNull() ?: 0,
            preRelease = hasPre,
        )
    }

    fun isNewerVersion(current: String, latest: String): Boolean {
        val a = parseSemver(latest)
        val b = parseSemver(current)
        if (a.major != b.major) return a.major > b.major
        if (a.minor != b.minor) return a.minor > b.minor
        if (a.patch != b.patch) return a.patch > b.patch
        // Stable release (preRelease=false) is newer than same-version pre-release (preRelease=true)
        return b.preRelease && !a.preRelease
    }

    internal fun isTrustedUpdateUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty() || trimmed.length > 2048 || trimmed.any { it.isISOControl() || it.isWhitespace() }) {
            return false
        }
        val lower = trimmed.lowercase(Locale.US)
        if (!lower.startsWith("https://")) return false
        if (lower.contains("\\") || lower.contains("%2e") || lower.contains("%2f") || lower.contains("..")) {
            return false
        }
        val uri = try {
            URI(trimmed).normalize()
        } catch (_: Throwable) {
            return false
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (!uri.rawUserInfo.isNullOrEmpty()) return false
        if (uri.port != -1 && uri.port != 443) return false
        val host = uri.host?.lowercase(Locale.US) ?: return false
        val path = uri.rawPath.orEmpty()
        if (path.contains("..")) return false
        if (host == "github.com") {
            return path.startsWith("/$GITHUB_REPO/releases/download/")
        }
        return host == "objects.githubusercontent.com" || host == "release-assets.githubusercontent.com"
    }

    fun checkForUpdate(currentVersion: String): UpdateCheckOutcome {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(RELEASES_API_URL).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 8000
                readTimeout = 12000
                setRequestProperty("User-Agent", "Manticore-Compose-Launcher/$currentVersion")
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            val code = conn.responseCode
            if (code == 404) return UpdateCheckOutcome.UpToDate(currentVersion, null)
            if (code == 403) return UpdateCheckOutcome.Error("GitHub API rate limit reached — try again in a few minutes.")
            if (code !in 200..299) return UpdateCheckOutcome.Error("GitHub HTTP $code")

            val out = ByteArrayOutputStream()
            conn.inputStream.use { inp ->
                val buf = ByteArray(16_384)
                var total = 0
                while (true) {
                    val n = inp.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > 2 * 1024 * 1024) return UpdateCheckOutcome.Error("Release metadata exceeded size limit.")
                    out.write(buf, 0, n)
                }
            }
            val gh = JSONObject(String(out.toByteArray(), Charsets.UTF_8))
            val tag = gh.optString("tag_name", "")
            if (tag.isEmpty()) return UpdateCheckOutcome.UpToDate(currentVersion, null)
            val cleanVer = tag.trim().trimStart('v', 'V')
            if (!isNewerVersion(currentVersion, cleanVer)) {
                return UpdateCheckOutcome.UpToDate(currentVersion, cleanVer)
            }

            val assets = gh.optJSONArray("assets")
            var chosen: ReleaseInfo? = null
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name", "")
                    val dlUrl = a.optString("browser_download_url", "")
                    val size = a.optLong("size", 0L)
                    val digest = a.optString("digest", "").trim()
                    val sha256 = if (digest.startsWith("sha256:", ignoreCase = true)) {
                        digest.substringAfter(':').lowercase(Locale.US).takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }.orEmpty()
                    } else ""
                    if (name.lowercase(Locale.US).endsWith(".apk") && isTrustedUpdateUrl(dlUrl)) {
                        val pub = gh.optString("published_at", "").split('T').firstOrNull().orEmpty()
                        val title = gh.optString("name", "").trim().ifEmpty { "Manticore Launcher $tag" }
                        val notes = gh.optString("body", "").trim().ifEmpty { "Performance improvements and bug fixes." }
                        chosen = ReleaseInfo(
                            version = cleanVer,
                            tag = tag,
                            title = title,
                            notes = notes,
                            publishedDate = pub,
                            apkName = name,
                            apkUrl = dlUrl,
                            apkSize = size,
                            apkSha256 = sha256,
                        )
                        break
                    }
                }
            }
            if (chosen == null) {
                UpdateCheckOutcome.Error("Release $tag was found, but no .apk file is attached yet.")
            } else {
                UpdateCheckOutcome.Available(chosen)
            }
        } catch (t: Throwable) {
            UpdateCheckOutcome.Error("Could not reach GitHub: ${t.message ?: t.javaClass.simpleName}")
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {
            }
        }
    }

    fun downloadApk(
        url: String,
        cacheDir: String,
        expectedSize: Long,
        expectedSha256: String = "",
        onProgress: (Long, Long) -> Unit,
    ): Result<String> {
        if (!isTrustedUpdateUrl(url)) {
            return Result.failure(IllegalArgumentException("Untrusted update download URL (HTTPS GitHub host required)."))
        }
        if (expectedSize > MAX_APK_BYTES) {
            return Result.failure(IllegalArgumentException("Update APK exceeds 120 MB safety limit."))
        }
        var curUrl = url.trim()
        var conn: HttpURLConnection? = null
        val dir = File(cacheDir).apply { mkdirs() }
        val partFile = File(dir, "astryx_update.apk.part")
        val finalFile = File(dir, "astryx_update.apk")

        try {
            var activeConn: HttpURLConnection? = null
            var activeCode = -1
            for (hop in 0..5) {
                if (!isTrustedUpdateUrl(curUrl)) {
                    return Result.failure(IllegalStateException("Untrusted redirect target during update download."))
                }
                val c = (URL(curUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 12_000
                    readTimeout = 60_000
                    setRequestProperty("User-Agent", "Manticore-Compose-Launcher-Updater/1.0")
                }
                conn = c
                val code = c.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = c.getHeaderField("Location")?.trim()
                    c.disconnect()
                    conn = null
                    if (loc.isNullOrEmpty()) return Result.failure(IllegalStateException("Redirect missing Location header."))
                    curUrl = URL(URL(curUrl), loc).toString()
                    continue
                }
                activeConn = c
                activeCode = code
                break
            }
            if (activeConn == null) {
                return Result.failure(IllegalStateException("Too many redirects during update download."))
            }
            if (activeCode !in 200..299) {
                return Result.failure(IllegalStateException("Update download failed with HTTP $activeCode."))
            }
            val clHeader = activeConn.contentLengthLong
            if (clHeader > MAX_APK_BYTES) {
                return Result.failure(IllegalStateException("Update APK exceeds 120 MB safety limit."))
            }
            val contentLen = if (clHeader > 0) clHeader else expectedSize

            var downloaded = 0L
            var lastReport = 0L
            val magic = ByteArray(4)
            var magicLen = 0
            val md = if (expectedSha256.length == 64) MessageDigest.getInstance("SHA-256") else null

            FileOutputStream(partFile).use { fos ->
                activeConn.inputStream.use { inp ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        if (magicLen < 4) {
                            val take = minOf(4 - magicLen, n)
                            System.arraycopy(buf, 0, magic, magicLen, take)
                            magicLen += take
                            if (magicLen == 4) {
                                if (magic[0] != 'P'.code.toByte() || magic[1] != 'K'.code.toByte() ||
                                    magic[2] != 3.toByte() || magic[3] != 4.toByte()
                                ) {
                                    partFile.delete()
                                    return Result.failure(IllegalStateException("Downloaded file is not a valid Android APK."))
                                }
                            }
                        }
                        md?.update(buf, 0, n)
                        fos.write(buf, 0, n)
                        downloaded += n.toLong()
                        if (downloaded > MAX_APK_BYTES) {
                            partFile.delete()
                            return Result.failure(IllegalStateException("Downloaded APK exceeded 120 MB safety limit."))
                        }
                        if (downloaded - lastReport >= 128L * 1024L) {
                            lastReport = downloaded
                            onProgress(downloaded, maxOf(contentLen, downloaded))
                        }
                    }
                    fos.flush()
                }
            }

            if (magicLen < 4 || downloaded < 100_000L) {
                partFile.delete()
                return Result.failure(IllegalStateException("Downloaded APK was unexpectedly small."))
            }
            if (expectedSize > 0 && downloaded != expectedSize) {
                partFile.delete()
                return Result.failure(IllegalStateException("Downloaded APK size mismatch."))
            }
            if (md != null) {
                val actualSha = md.digest().joinToString("") { "%02x".format(it) }
                if (!actualSha.equals(expectedSha256, ignoreCase = true)) {
                    partFile.delete()
                    return Result.failure(IllegalStateException("Downloaded APK SHA-256 digest mismatch."))
                }
            }
            onProgress(downloaded, maxOf(contentLen, downloaded))
            if (!partFile.renameTo(finalFile)) {
                finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.delete()
                    return Result.failure(IllegalStateException("Could not finalize APK file."))
                }
            }
            return Result.success(finalFile.absolutePath)
        } catch (t: Throwable) {
            partFile.delete()
            return Result.failure(IllegalStateException("Download failed: ${t.message ?: t.javaClass.simpleName}"))
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {
            }
        }
    }
}
