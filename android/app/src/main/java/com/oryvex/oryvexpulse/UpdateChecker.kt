package com.oryvex.oryvexpulse

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseUpdate(
    val version: String,
    val pageUrl: String,
    val apkUrl: String?
)

object UpdateChecker {
    private const val API_URL = "https://api.github.com/repos/TernuxPJ/OryvexPulse/releases/latest"

    private fun parseSemVer(raw: String): Triple<Int, Int, Int>? {
        val clean = raw.trim().removePrefix("v").removePrefix("V").substringBefore("-")
        val parts = clean.split(".")
        val maj = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val min = parts.getOrNull(1)?.toIntOrNull() ?: 0
        val pat = parts.getOrNull(2)?.toIntOrNull() ?: 0
        return Triple(maj, min, pat)
    }

    private fun isNewer(current: String, latest: String): Boolean {
        val c = parseSemVer(current) ?: return latest != current
        val l = parseSemVer(latest) ?: return latest != current
        if (l.first != c.first) return l.first > c.first
        if (l.second != c.second) return l.second > c.second
        return l.third > c.third
    }

    fun check(currentVersion: String): Result<ReleaseUpdate?> {
        return runCatching {
            val conn = (URL(API_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("User-Agent", "OryvexPulse-Android/$currentVersion")
                setRequestProperty("Accept", "application/vnd.github+json")
            }
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            if (json.optBoolean("draft", false) || json.optBoolean("prerelease", false)) {
                return@runCatching null
            }
            val tag = json.optString("tag_name", "").trim()
            val latest = tag.removePrefix("v").removePrefix("V")
            if (latest.isEmpty() || !isNewer(currentVersion, latest)) {
                return@runCatching null
            }
            val pageUrl = json.optString("html_url", "https://github.com/TernuxPJ/OryvexPulse/releases/latest")
            var apkUrl: String? = null
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name", "")
                    val dl = a.optString("browser_download_url", "")
                    if (name.endsWith("-universal.apk") && dl.startsWith("https://github.com/TernuxPJ/OryvexPulse/releases/download/")) {
                        apkUrl = dl
                        break
                    }
                }
            }
            ReleaseUpdate(version = latest, pageUrl = pageUrl, apkUrl = apkUrl)
        }
    }
}
