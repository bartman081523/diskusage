package com.google.android.diskusage.utils

import java.net.HttpURLConnection
import java.net.URL
import timber.log.Timber

/**
 * Lightweight update check against the public GitHub releases API.
 *
 * The startup check is strictly best-effort: any network error, timeout or
 * malformed response silently returns `null` and never delays or blocks the
 * app. Only when a newer release is found does the UI show a small dialog
 * linking to the release page.
 */
object UpdateChecker {

    const val RELEASES_LATEST_URL =
        "https://api.github.com/repos/bartman081523/diskusage/releases/latest"
    const val RELEASES_PAGE_URL =
        "https://github.com/bartman081523/diskusage/releases/latest"

    data class ReleaseInfo(
        val tagName: String,
        val versionName: String
    )

    /** Minimal HTTP response for [get]. */
    class ReleaseHttpResponse(val code: Int, val body: String?)

    /** Fetches the latest release, returning `null` on any failure. */
    @JvmStatic
    fun fetchLatestRelease(): ReleaseInfo? {
        return try {
            val response = get(RELEASES_LATEST_URL)
            if (response.code != 200) return null
            parseLatestRelease(response.body)
        } catch (t: Throwable) {
            Timber.d(t, "Update check failed")
            null
        }
    }

    internal fun get(url: String): ReleaseHttpResponse {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5_000
            readTimeout = 5_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "DiskUsage")
        }
        return try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }
            ReleaseHttpResponse(code, body)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Extracts a release from a JSON body of the GitHub "latest release"
     * endpoint. Returns `null` for drafts, prereleases, malformed JSON or
     * unparseable tags.
     */
    @JvmStatic
    fun parseLatestRelease(json: String?): ReleaseInfo? {
        if (json.isNullOrBlank()) return null
        if (jsonBooleanField(json, "draft") == true) return null
        if (jsonBooleanField(json, "prerelease") == true) return null
        val tag = jsonStringField(json, "tag_name") ?: return null
        val version = parseVersionName(tag) ?: return null
        return ReleaseInfo(tagName = tag, versionName = version)
    }

    /**
     * Parses `v5.0.6`, `5.0.6`, `v5.0.6-beta1` etc. to `5.0.6` (prerelease
     * suffixes are dropped). Returns `null` for anything not starting with a
     * dotted numeric version.
     */
    @JvmStatic
    fun parseVersionName(tag: String?): String? {
        if (tag.isNullOrBlank()) return null
        val trimmed = tag.trim().removePrefix("v").removePrefix("V")
        val numeric = trimmed.takeWhile { it.isDigit() || it == '.' }
        if (numeric.isEmpty() || !numeric[0].isDigit() || numeric.endsWith(".")) return null
        val parts = numeric.split('.')
        if (parts.any { it.isEmpty() || !it.all(Char::isDigit) }) return null
        return numeric
    }

    /**
     * Compares two dotted version strings numerically (`5.0.10` > `5.0.9`).
     * Missing trailing segments count as zero (`5.1` == `5.1.0`).
     */
    @JvmStatic
    fun compareVersions(a: String, b: String): Int {
        val left = a.trim().removePrefix("v").removePrefix("V").split('.')
        val right = b.trim().removePrefix("v").removePrefix("V").split('.')
        val size = maxOf(left.size, right.size)
        for (i in 0 until size) {
            val l = left.getOrNull(i)?.toLongOrNull() ?: 0L
            val r = right.getOrNull(i)?.toLongOrNull() ?: 0L
            if (l != r) return l.compareTo(r)
        }
        return 0
    }

    /** True when [latest] names a strictly newer version than [current]. */
    @JvmStatic
    fun isNewerVersion(current: String, latest: String?): Boolean {
        val latestParsed = parseVersionName(latest) ?: return false
        val currentParsed = parseVersionName(current) ?: return false
        return compareVersions(latestParsed, currentParsed) > 0
    }

    /**
     * Returns the release only when it is newer than [currentVersionName].
     * Used by the startup check to decide whether to show the update dialog.
     */
    @JvmStatic
    fun checkForUpdate(currentVersionName: String): ReleaseInfo? {
        val latest = fetchLatestRelease() ?: return null
        return if (isNewerVersion(currentVersionName, latest.versionName)) latest else null
    }

    // Minimal top-level JSON field extractors (avoids org.json stubs in JVM tests).
    private val stringFieldPattern = Regex("\"((?:\\\\.|[^\"\\\\])*)\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
    private val booleanFieldPattern = Regex("\"((?:\\\\.|[^\"\\\\])*)\"\\s*:\\s*(true|false)")

    private fun jsonStringField(json: String, key: String): String? {
        for (match in stringFieldPattern.findAll(json)) {
            if (unescapeJsonString(match.groupValues[1]) == key) {
                return unescapeJsonString(match.groupValues[2])
            }
        }
        return null
    }

    private fun jsonBooleanField(json: String, key: String): Boolean? {
        for (match in booleanFieldPattern.findAll(json)) {
            if (unescapeJsonString(match.groupValues[1]) == key) {
                return match.groupValues[2].toBoolean()
            }
        }
        return null
    }

    private fun unescapeJsonString(value: String): String {
        if (!value.contains('\\')) return value
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c != '\\' || i + 1 >= value.length) {
                out.append(c)
                i++
                continue
            }
            when (val next = value[i + 1]) {
                '"', '\\', '/' -> out.append(next)
                'n' -> out.append('\n')
                'r' -> out.append('\r')
                't' -> out.append('\t')
                'b' -> out.append('\b')
                'f' -> out.append('\u000C')
                'u' -> {
                    if (i + 6 <= value.length) {
                        val hex = value.substring(i + 2, i + 6)
                        val code = hex.toIntOrNull(16)
                        if (code != null) {
                            out.append(code.toChar())
                            i += 6
                            continue
                        }
                    }
                    out.append(next)
                }
                else -> out.append(next)
            }
            i += 2
        }
        return out.toString()
    }
}
