package com.example.data

import android.util.Log
import com.example.model.GeneratedLine
import com.example.model.LineTone
import com.example.model.SituationCategory
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.UUID

private const val TAG = "PickupAiRepository"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class PickupAiRepository {
    private val responseSchema = Schema.obj(
        properties = mapOf(
            "lines" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "text" to Schema.string(
                            description = "Естественная, уважительная фраза для знакомства на русском языке (1-2 предложения, 20-260 символов)."
                        ),
                        "contextTip" to Schema.string(
                            description = "Короткий практический совет по интонации или продолжению разговора (до 120 символов)."
                        ),
                    )
                ),
                description = "Ровно 4 разных варианта фраз для знакомства.",
            )
        )
    )

    private val sharedSystemInstruction = content {
        text(
            "Ты — тактичный, остроумный помощник по живому общению и знакомствам на русском языке. " +
                "Ты придумываешь тёплые, уважительные, естественные и обаятельные фразы (подкаты) " +
                "для знакомства с девушками, в том числе приехавшими в новый город на работу или учёбу. " +
                "Правила: всегда проявляй искреннее уважение и доброжелательность; избегай любых обидных стереотипов, " +
                "уничижительных выражений, грубости и пошлости; фразы должны звучать живо, по-русски естественно, " +
                "легко произноситься вслух и вызывать улыбку. Всегда возвращай ровно 4 разных варианта."
        )
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = this@PickupAiRepository.responseSchema
        maxOutputTokens = 4096
        temperature = 0.9f
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = sharedSystemInstruction,
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = sharedSystemInstruction,
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun generatePickupLines(
        category: SituationCategory,
        tone: LineTone,
        customContext: String,
    ): List<GeneratedLine> {
        val extraDetails = customContext.trim()
        val prompt = buildString {
            append("Придумай 4 оригинальные, естественные и уважительные фразы для знакомства.\n")
            append("Ситуация: ${category.promptContext}.\n")
            append("Тон общения: ${tone.promptGuidance}.\n")
            if (extraDetails.isNotEmpty()) {
                append("Дополнительные детали обстановки: $extraDetails.\n")
            }
            append("Сделай фразы разными по стилю захода, чтобы их было приятно произнести вслух.")
        }

        val jsonString = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("Модель вернула пустой ответ. Попробуйте ещё раз.")
        }

        val root = JSONObject(jsonString)
        val array = root.getJSONArray("lines")
        val results = mutableListOf<GeneratedLine>()
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val lineText = item.optString("text", "").trim()
            val tipText = item.optString("contextTip", "").trim()
            if (lineText.isNotEmpty()) {
                results.add(
                    GeneratedLine(
                        localId = UUID.randomUUID().toString(),
                        text = lineText.take(600),
                        contextTip = tipText.take(300),
                        category = category,
                        tone = tone,
                    )
                )
            }
        }
        if (results.isEmpty()) {
            throw IllegalStateException("Не удалось разобрать сгенерированные фразы.")
        }
        return results
    }
}
