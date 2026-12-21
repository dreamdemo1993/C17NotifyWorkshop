package com.c17.notify.workshop.update

import com.c17.notify.workshop.BuildConfig
import com.c17.notify.workshop.core.ModuleInfo
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object UpdateChecker {

    data class Result(
        val hasUpdate: Boolean,
        val message: String,
        val releaseUrl: String = ModuleInfo.RELEASES_PAGE,
    )

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(18, TimeUnit.SECONDS)
        .build()

    fun check(): Result = try {
        val request = Request.Builder()
            .url(ModuleInfo.RELEASES_API)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "C17NotifyWorkshop/${BuildConfig.VERSION_NAME}")
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            val body = response.body.string().trim()
            when (response.code) {
                404 -> Result(
                    hasUpdate = false,
                    message = "尚未发布 Release，可前往 GitHub 查看仓库。",
                    releaseUrl = ModuleInfo.PROJECT_URL,
                )
                in 200..299 -> parseRelease(body)
                else -> Result(
                    hasUpdate = false,
                    message = "检查失败（HTTP ${response.code}）",
                )
            }
        }
    } catch (exception: Exception) {
        Result(
            hasUpdate = false,
            message = "检查更新失败：${exception.localizedMessage ?: exception.javaClass.simpleName}",
        )
    }

    private fun parseRelease(body: String): Result {
        val json = JSONObject(body)
        val tag = json.optString("tag_name").orEmpty()
        val htmlUrl = json.optString("html_url").ifBlank { ModuleInfo.RELEASES_PAGE }
        val notes = json.optString("body").orEmpty().trim().take(800)
        val comparison = compareReleaseVersions(tag, BuildConfig.VERSION_NAME)
            ?: return Result(hasUpdate = false, message = "无法识别版本号，请前往 GitHub 核对", releaseUrl = htmlUrl)
        return if (comparison > 0) {
            Result(
                hasUpdate = true,
                message = buildString {
                    append("发现新版本：$tag\n")
                    append("当前版本：${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    if (notes.isNotEmpty()) {
                        append("\n\n")
                        append(notes)
                    }
                },
                releaseUrl = htmlUrl,
            )
        } else {
            Result(
                hasUpdate = false,
                message = "已是最新版本（${BuildConfig.VERSION_NAME}）\n最新 Release：$tag",
                releaseUrl = htmlUrl,
            )
        }
    }

}

// Includes the historical re.19 and v3.4.5-cn tags. Never turn malformed components into zero.
private val versionPattern = Regex("""(?:re\.?|v)?([0-9]+(?:\.[0-9]+)*)(?:-cn)?""")

internal fun compareReleaseVersions(left: String, right: String): Int? {
    fun parse(raw: String): List<Int>? {
        val digits = versionPattern.matchEntire(raw.trim())?.groupValues?.get(1) ?: return null
        return digits.split('.').map { it.toIntOrNull() ?: return null }
    }
    val a = parse(left) ?: return null
    val b = parse(right) ?: return null
    for (index in 0 until maxOf(a.size, b.size)) {
        val order = a.getOrElse(index) { 0 }.compareTo(b.getOrElse(index) { 0 })
        if (order != 0) return order
    }
    return 0
}
