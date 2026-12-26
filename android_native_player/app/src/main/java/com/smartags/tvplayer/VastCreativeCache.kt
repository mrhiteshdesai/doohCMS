package com.smartags.tvplayer

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Caches VAST creatives on disk keyed by playlist-item slot + creative identity.
 * VAST XML is always fetched fresh elsewhere; media is downloaded only when identity changes.
 */
class VastCreativeCache(
    context: Context,
    private val httpClient: OkHttpClient
) {
    private val root = File(context.filesDir, "media-cache/vast").apply { mkdirs() }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        root.deleteRecursively()
        root.mkdirs()
    }

    /**
     * Identity must change when DV360 replaces the media file even if Ad/Creative XML ids stay the same.
     * Signed CDN query params are ignored so the same creative is not re-downloaded every loop.
     */
    fun identityFor(fill: VastFill): String {
        val creative = fill.creativeId?.trim().orEmpty()
        val ad = fill.adId?.trim().orEmpty()
        val pathKey = stableMediaKey(fill.mediaUrl)
        return "m_${shortHash("$creative|$ad|$pathKey")}"
    }

    fun pathKeyFor(fill: VastFill): String = stableMediaKey(fill.mediaUrl)

    suspend fun ensureCached(
        context: Context,
        slotItemId: String,
        fill: VastFill
    ): Pair<File?, Boolean> = withContext(Dispatchers.IO) {
        val identity = identityFor(fill)
        val pathKey = pathKeyFor(fill)
        val slotDir = File(root, safe(slotItemId)).apply { mkdirs() }
        val ext = extensionFor(fill.mimeType, fill.mediaUrl)
        val target = File(slotDir, "$identity$ext")
        val meta = File(slotDir, "$identity.meta.json")

        // Remove previous creatives for this slot (ad/media changed).
        slotDir.listFiles()?.forEach { file ->
            if (file.isFile &&
                file.name != target.name &&
                file.name != meta.name &&
                !file.name.endsWith(".part")
            ) {
                runCatching { file.delete() }
            }
        }

        val metaMatches = runCatching {
            if (!meta.exists()) return@runCatching false
            val json = JSONObject(meta.readText())
            json.optString("pathKey") == pathKey &&
                json.optString("creativeId") == (fill.creativeId ?: "") &&
                json.optString("adId") == (fill.adId ?: "")
        }.getOrDefault(false)

        if (target.exists() && target.length() > 0L && metaMatches) {
            NativeOpsLogger.log(
                context,
                "INFO",
                "VAST creative cache hit",
                JSONObject()
                    .put("slotItemId", slotItemId)
                    .put("identity", identity)
                    .put("pathKey", pathKey.take(200))
                    .put("bytes", target.length())
                    .put("creativeId", fill.creativeId ?: JSONObject.NULL)
                    .put("adId", fill.adId ?: JSONObject.NULL)
            )
            return@withContext target to false
        }

        // Stale file with same identity hash is unexpected; force replace.
        runCatching { if (target.exists()) target.delete() }
        runCatching { if (meta.exists()) meta.delete() }

        val part = File(slotDir, "$identity$ext.part")
        runCatching { if (part.exists()) part.delete() }

        val ok = runCatching {
            val req = Request.Builder()
                .url(fill.mediaUrl)
                .header("Cache-Control", "no-cache")
                .header("Pragma", "no-cache")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("HTTP ${resp.code}")
                }
                val body = resp.body ?: throw IllegalStateException("Empty body")
                part.outputStream().use { out ->
                    body.byteStream().use { input -> input.copyTo(out) }
                }
            }
            if (!part.exists() || part.length() <= 0L) {
                throw IllegalStateException("Downloaded empty creative")
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            meta.writeText(
                JSONObject()
                    .put("pathKey", pathKey)
                    .put("creativeId", fill.creativeId ?: "")
                    .put("adId", fill.adId ?: "")
                    .put("mediaUrl", fill.mediaUrl.take(500))
                    .put("savedAt", System.currentTimeMillis())
                    .toString()
            )
            true
        }.onFailure { err ->
            runCatching { part.delete() }
            NativeOpsLogger.log(
                context,
                "ERROR",
                "VAST creative download failed",
                JSONObject()
                    .put("slotItemId", slotItemId)
                    .put("identity", identity)
                    .put("pathKey", pathKey.take(200))
                    .put("message", err.message ?: "")
                    .put("mediaUrl", fill.mediaUrl.take(300))
            )
        }.getOrDefault(false)

        if (ok) {
            NativeOpsLogger.log(
                context,
                "INFO",
                "VAST creative downloaded",
                JSONObject()
                    .put("slotItemId", slotItemId)
                    .put("identity", identity)
                    .put("pathKey", pathKey.take(200))
                    .put("bytes", target.length())
                    .put("creativeId", fill.creativeId ?: JSONObject.NULL)
                    .put("adId", fill.adId ?: JSONObject.NULL)
            )
            target to true
        } else {
            null to false
        }
    }

    private fun stableMediaKey(mediaUrl: String): String {
        val trimmed = mediaUrl.trim()
        val withoutQuery = trimmed.substringBefore('?')
        return withoutQuery.ifBlank { trimmed }
    }

    private fun extensionFor(mimeType: String, mediaUrl: String): String {
        val mime = mimeType.lowercase()
        return when {
            mime.contains("webm") -> ".webm"
            mime.contains("mp4") || mime.contains("mpeg") -> ".mp4"
            else -> {
                val fromUrl = mediaUrl.substringBefore('?').substringAfterLast('.', "")
                if (fromUrl.length in 2..4) ".$fromUrl" else ".mp4"
            }
        }
    }

    private fun safe(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifBlank { "unknown" }

    private fun shortHash(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(16)
}
