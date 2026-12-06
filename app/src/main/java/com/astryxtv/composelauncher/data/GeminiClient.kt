package com.astryxtv.composelauncher.data

import android.util.Base64
import com.astryxtv.composelauncher.model.DEFAULT_GEMINI_MODEL
import com.astryxtv.composelauncher.model.GEMINI_MODELS
import com.astryxtv.composelauncher.model.GEMINI_TTS_MODEL
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class GeminiReply(
    val interactionId: String,
    val text: String,
    val ttsWav: ByteArray? = null,
)

object GeminiClient {
    private const val GEMINI_INTERACTIONS_URL = "https://generativelanguage.googleapis.com/v1beta/interactions"
    private const val MAX_GEMINI_RESP_BYTES = 16 * 1024 * 1024
    private const val MAX_VOICE_WAV_BYTES = 6 * 1024 * 1024

    fun sanitizeApiKey(raw: String): String =
        raw.trim().filter { it.code in 0x21..0x7E }.take(256)

    private fun redactKey(msg: String, key: String): String =
        if (key.length >= 6) msg.replace(key, "[REDACTED]") else msg

    fun nextModel(current: String): String {
        val idx = GEMINI_MODELS.indexOf(current).let { if (it >= 0) (it + 1) % GEMINI_MODELS.size else 0 }
        return GEMINI_MODELS[idx]
    }

    private fun postInteractionJson(apiKey: String, body: JSONObject): Result<JSONObject> {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Gemini API key not set. Open Phone Companion (http://<TV-IP>:8787) to paste your key."))
        }
        val key = sanitizeApiKey(trimmed)
        if (key != trimmed || key.length < 8) {
            return Result.failure(IllegalArgumentException("Gemini API key contains invalid characters. Re-paste a valid key in Phone Companion."))
        }
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(GEMINI_INTERACTIONS_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 45_000
                doOutput = true
                setRequestProperty("x-goog-api-key", key)
                setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { os ->
                os.write(body.toString().toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val contentLen = conn.contentLengthLong
            if (contentLen > MAX_GEMINI_RESP_BYTES) {
                return Result.failure(IllegalStateException("Gemini response exceeded 16 MB safety limit."))
            }
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = if (stream != null) {
                val bufOut = ByteArrayOutputStream(if (contentLen in 1..65_536) contentLen.toInt() else 16_384)
                stream.use { inp ->
                    val chunk = ByteArray(16_384)
                    var total = 0
                    while (true) {
                        val n = inp.read(chunk)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_GEMINI_RESP_BYTES) {
                            return Result.failure(IllegalStateException("Gemini response exceeded 16 MB safety limit."))
                        }
                        bufOut.write(chunk, 0, n)
                    }
                }
                String(bufOut.toByteArray(), Charsets.UTF_8)
            } else {
                ""
            }
            if (code in 200..299) {
                Result.success(JSONObject(text))
            } else {
                val detail = try {
                    JSONObject(text).optJSONObject("error")?.optString("message").orEmpty()
                } catch (_: Throwable) {
                    ""
                }.ifEmpty { text.take(180) }.let { redactKey(it, key) }
                Result.failure(IllegalStateException("Gemini HTTP $code: ${detail.ifEmpty { "Request failed" }}"))
            }
        } catch (t: Throwable) {
            val safeMsg = redactKey(t.message ?: t.javaClass.simpleName, key).take(160)
            Result.failure(IllegalStateException("Gemini network error: $safeMsg"))
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {
            }
        }
    }

    private fun createInteraction(
        apiKey: String,
        model: String,
        input: Any,
        systemInstruction: String,
        previousInteractionId: String?,
    ): Result<GeminiReply> {
        val modelName = model.trim().let { if (it in GEMINI_MODELS) it else DEFAULT_GEMINI_MODEL }
        val body = JSONObject().apply {
            put("model", modelName)
            put("input", input)
            put("system_instruction", systemInstruction)
            if (!previousInteractionId.isNullOrBlank()) {
                put("previous_interaction_id", previousInteractionId)
            }
        }
        val resp = postInteractionJson(apiKey, body).getOrElse { return Result.failure(it) }
        val interactionId = resp.optString("id", "")
        val text = extractOutputText(resp) ?: return Result.failure(IllegalStateException("Gemini returned no text output."))
        return Result.success(GeminiReply(interactionId = interactionId, text = text, ttsWav = null))
    }

    fun synthesizeSpeechWav(apiKey: String, text: String): ByteArray? {
        val spoken = text.trim()
        if (spoken.isEmpty() || apiKey.trim().isEmpty()) return null
        val body = JSONObject().apply {
            put("model", GEMINI_TTS_MODEL)
            put(
                "input",
                JSONArray().put(
                    JSONObject().apply {
                        put("type", "user_input")
                        put(
                            "content",
                            JSONArray().put(
                                JSONObject().apply {
                                    put("type", "text")
                                    put("text", spoken)
                                    put(
                                        "annotations",
                                        JSONArray().put(
                                            JSONObject().apply {
                                                put("type", "speech_metadata")
                                                put("style", "warm, natural, friendly conversational TV assistant")
                                            },
                                        ),
                                    )
                                },
                            ),
                        )
                    },
                ),
            )
            put("response_format", JSONObject().apply { put("type", "audio") })
            put(
                "generation_config",
                JSONObject().apply {
                    put("speech_config", JSONArray().put(JSONObject().apply { put("voice", "Puck") }))
                },
            )
        }
        val resp = postInteractionJson(apiKey, body).getOrNull() ?: return null
        return extractOutputAudioBytes(resp)
    }

    fun askTvAssistant(
        apiKey: String,
        model: String,
        prompt: String,
        previousInteractionId: String?,
        tvContext: String,
        withTts: Boolean,
    ): Result<GeminiReply> {
        val sys = "You are Gemini Voice Assistant built into Astryx TV Launcher on Android TV. " +
            "Reply naturally in conversational spoken sentences (plain text only, no bullet symbols, " +
            "no markdown asterisks or tables), ideally 1 to 3 concise sentences suitable to read aloud on TV. " +
            "Context: $tvContext"
        val reply = createInteraction(apiKey, model, prompt, sys, previousInteractionId).getOrElse { return Result.failure(it) }
        val wav = if (withTts) synthesizeSpeechWav(apiKey, reply.text) else null
        return Result.success(reply.copy(ttsWav = wav))
    }

    fun askTvVoiceAssistant(
        apiKey: String,
        model: String,
        wavBytes: ByteArray,
        mimeType: String,
        previousInteractionId: String?,
        tvContext: String,
    ): Result<GeminiReply> {
        if (wavBytes.size < 800) {
            return Result.failure(IllegalArgumentException("No clear speech detected — speak closer to the mic and try again."))
        }
        if (wavBytes.size > MAX_VOICE_WAV_BYTES) {
            return Result.failure(IllegalArgumentException("Voice recording exceeded 6 MB limit."))
        }
        val b64Audio = try {
            Base64.encodeToString(wavBytes, Base64.NO_WRAP)
        } catch (t: Throwable) {
            return Result.failure(IllegalStateException("Could not encode voice clip: ${t.javaClass.simpleName}"))
        }
        val sys = "You are Gemini Voice Assistant built into Astryx TV Launcher on Android TV. " +
            "The user is speaking aloud to their TV. Listen carefully to their spoken audio and answer " +
            "directly in warm, natural, conversational plain text (no markdown symbols, asterisks, or bullet lists) " +
            "in 1 to 3 concise sentences ready to be spoken aloud. Context: $tvContext"
        val input = JSONArray()
            .put(
                JSONObject().apply {
                    put("type", "text")
                    put("text", "Listen to the user's spoken request and reply naturally.")
                },
            )
            .put(
                JSONObject().apply {
                    put("type", "audio")
                    put("data", b64Audio)
                    put("mime_type", mimeType)
                },
            )
        val reply = createInteraction(apiKey, model, input, sys, previousInteractionId).getOrElse { return Result.failure(it) }
        val wav = synthesizeSpeechWav(apiKey, reply.text)
        return Result.success(reply.copy(ttsWav = wav))
    }

    fun generateA2uiSurface(
        apiKey: String,
        model: String,
        prompt: String,
        tvContext: String,
    ): Result<String> {
        val sys = "You generate ONLY raw valid JSON (no markdown code fences, no prose) representing an A2UI v1.0 " +
            "message array for Astryx TV Launcher. Return a JSON array with two objects: " +
            "1) {\"version\":\"1.0\",\"createSurface\":{\"surfaceId\":\"gemini_surface\",\"catalogId\":\"https://astryxtv.local/catalogs/tv-v1.json\"}} " +
            "2) {\"version\":\"1.0\",\"updateComponents\":{\"surfaceId\":\"gemini_surface\",\"components\":[...]}} " +
            "Components must include one root TvShelf ({\"id\":\"root\",\"component\":\"TvShelf\",\"title\":\"...\",\"children\":[\"c1\",\"c2\",\"c3\"]}) " +
            "and 2 to 4 TvWidgetCard items ({\"id\":\"c1\",\"component\":\"TvWidgetCard\",\"title\":\"...\",\"value\":\"...\",\"subtitle\":\"...\"}). " +
            "Keep titles, values, and subtitles crisp and TV-friendly. Context: $tvContext"
        val reply = createInteraction(apiKey, model, prompt, sys, null).getOrElse { return Result.failure(it) }
        return Result.success(stripJsonFences(reply.text))
    }

    private fun extractOutputText(valObj: JSONObject): String? {
        val steps = valObj.optJSONArray("steps") ?: return null
        val trailing = ArrayList<String>()
        for (i in steps.length() - 1 downTo 0) {
            val step = steps.optJSONObject(i) ?: continue
            val stepType = step.optString("type", "")
            if (stepType != "model_output") {
                if (trailing.isNotEmpty()) break
                continue
            }
            val parts = step.optJSONArray("content") ?: continue
            val sb = StringBuilder()
            for (j in 0 until parts.length()) {
                val part = parts.optJSONObject(j) ?: continue
                if (part.optString("type", "") == "text") {
                    sb.append(part.optString("text", ""))
                }
            }
            if (sb.isNotEmpty()) trailing.add(sb.toString())
        }
        if (trailing.isEmpty()) return null
        trailing.reverse()
        return trailing.joinToString("\n")
    }

    private fun extractOutputAudioBytes(valObj: JSONObject): ByteArray? {
        val steps = valObj.optJSONArray("steps") ?: return null
        for (i in steps.length() - 1 downTo 0) {
            val step = steps.optJSONObject(i) ?: continue
            if (step.optString("type", "") != "model_output") continue
            val parts = step.optJSONArray("content") ?: continue
            for (j in parts.length() - 1 downTo 0) {
                val part = parts.optJSONObject(j) ?: continue
                if (part.optString("type", "") == "audio") {
                    val b64 = part.optString("data", "")
                    if (b64.isNotEmpty()) {
                        try {
                            val bytes = Base64.decode(b64, Base64.DEFAULT)
                            if (bytes.isNotEmpty()) return bytes
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
        }
        return null
    }

    private fun stripJsonFences(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("```")) {
            var body = trimmed.removePrefix("```")
            if (body.startsWith("json", ignoreCase = true)) body = body.substring(4)
            body = body.trimStart('\r', '\n')
            if (body.endsWith("```")) body = body.removeSuffix("```")
            return body.trim()
        }
        return trimmed
    }
}
