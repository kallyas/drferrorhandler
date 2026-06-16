package com.github.kallyas

import com.github.kallyas.model.DRFError
import com.github.kallyas.model.DRFErrorResponse
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * Parses Django REST Framework error payloads into a flat, UI-friendly list of errors.
 *
 * DRF can return validation errors in several shapes:
 * - Field errors: `{"email": ["Enter a valid email address."]}`
 * - Nested serializer errors: `{"author": {"email": ["This field is required."]}}`
 * - List serializer errors: `[{}, {"title": ["This field is required."]}]`
 * - API exception errors: `{"detail": "Authentication credentials were not provided."}`
 * - Django debug HTML error pages for 404/500 responses
 *
 * The handler preserves nested paths with dot notation and list indexes, such as
 * `author.email` or `items[1].quantity`, so clients can attach messages to specific
 * form controls.
 */
object DRFErrorHandler {

    private const val MAX_RECURSION_DEPTH = 100
    private const val MAX_FALLBACK_MESSAGE_LENGTH = 1_000

    private val json = Json { ignoreUnknownKeys = true }

    private val errorDetailRegex =
        """ErrorDetail\(\s*(["'])((?:\\.|(?!\1).)*?)\1\s*,\s*code=(["'])((?:\\.|(?!\3).)*?)\3\s*\)""".toRegex()

    /**
     * Parses a raw JSON string from a DRF error response into a normalized [DRFErrorResponse].
     *
     * If [jsonString] is malformed, a single global fallback error is returned instead of
     * throwing. HTML error pages are summarized so clients do not display an entire debug page.
     * This makes the parser safe to call from networking error paths.
     *
     * The parser also accepts payloads where DRF's internal Python `ErrorDetail(...)`
     * representation has leaked into the response body and converts those values into
     * standard JSON strings before parsing.
     */
    fun parse(jsonString: String): DRFErrorResponse {
        val errors = mutableListOf<DRFError>()

        if (looksLikeHtml(jsonString)) {
            return DRFErrorResponse(listOf(DRFError(field = null, message = summarizeHtmlError(jsonString))))
        }

        runCatching {
            // Pre-process and sanitize the string if it contains ErrorDetail artifacts
            val sanitizedJson = sanitizeRawPayload(jsonString)

            val jsonElement = json.parseToJsonElement(sanitizedJson)
            extractErrors(jsonElement, null, errors)
        }.onFailure {
            // Fallback for completely unexpected formats or malformed JSON
            errors.add(DRFError(field = null, message = fallbackMessageForUnparseablePayload(jsonString)))
        }

        return DRFErrorResponse(errors)
    }

    /**
     * Converts raw Python-leaked ErrorDetail strings into standard JSON string tokens.
     * Example: ErrorDetail("This field is required.", code="required") -> "This field is required."
     */
    private fun sanitizeRawPayload(rawInput: String): String {
        if (!rawInput.contains("ErrorDetail")) return rawInput

        // JsonPrimitive emits a valid JSON string literal, including escaping quotes and backslashes.
        return rawInput.replace(errorDetailRegex) { matchResult ->
            val message = decodeEscapedPythonString(matchResult.groupValues[2])
            JsonPrimitive(message).toString()
        }
    }

    private fun decodeEscapedPythonString(value: String): String = buildString {
        var index = 0
        while (index < value.length) {
            val char = value[index]
            if (char == '\\' && index + 1 < value.length) {
                when (val escaped = value[index + 1]) {
                    '\\', '"', '\'' -> append(escaped)
                    'n' -> append('\n')
                    'r' -> append('\r')
                    't' -> append('\t')
                    else -> {
                        append(char)
                        append(escaped)
                    }
                }
                index += 2
            } else {
                append(char)
                index += 1
            }
        }
    }

    private fun fallbackMessageForUnparseablePayload(rawInput: String): String {
        if (rawInput.isBlank()) return "An unknown error occurred."

        return if (looksLikeHtml(rawInput)) {
            summarizeHtmlError(rawInput)
        } else {
            rawInput.toFallbackLength()
        }
    }

    private fun looksLikeHtml(rawInput: String): Boolean {
        val trimmed = rawInput.trimStart()
        return trimmed.startsWith("<!doctype html", ignoreCase = true) ||
            trimmed.startsWith("<html", ignoreCase = true) ||
            Regex("""<\s*(head|body|title)\b""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed)
    }

    private fun summarizeHtmlError(html: String): String {
        val title = Regex(
            """<\s*title\b[^>]*>(.*?)<\s*/\s*title\s*>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        ).find(html)
            ?.groupValues
            ?.get(1)
            ?.let(::normalizeHtmlText)

        if (!title.isNullOrBlank()) return title.toFallbackLength()

        val bodyText = normalizeHtmlText(html.replace(Regex("""<[^>]+>"""), " "))
        return bodyText.ifBlank { "Received an HTML error response." }.toFallbackLength()
    }

    private fun normalizeHtmlText(value: String): String =
        value
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace(Regex("""\s+"""), " ")
            .trim()

    private fun String.toFallbackLength(): String =
        if (length <= MAX_FALLBACK_MESSAGE_LENGTH) {
            this
        } else {
            take(MAX_FALLBACK_MESSAGE_LENGTH).trimEnd() + "..."
        }

    private fun extractErrors(
        element: JsonElement,
        currentPath: String?,
        errorList: MutableList<DRFError>,
        depth: Int = 0
    ) {
        if (depth > MAX_RECURSION_DEPTH) {
            errorList.add(DRFError(field = currentPath, message = "Error response is too deeply nested."))
            return
        }

        when (element) {
            is JsonObject -> {
                if (currentPath == null && element.containsKey("detail")) {
                    val detail = element["detail"]
                    if (detail is JsonPrimitive && detail.isString) {
                        errorList.add(DRFError(field = null, message = detail.content))
                        return
                    }
                }

                for ((key, value) in element) {
                    val isGlobalKey = key == "non_field_errors" || (currentPath == null && key == "detail")
                    val nextPath = when {
                        isGlobalKey -> currentPath
                        currentPath == null -> key
                        else -> "$currentPath.$key"
                    }

                    if (value is JsonArray && value.all { it is JsonPrimitive && it.isString }) {
                        value.forEach {
                            errorList.add(DRFError(field = nextPath, message = it.jsonPrimitive.content))
                        }
                    } else {
                        extractErrors(value, nextPath, errorList, depth + 1)
                    }
                }
            }

            is JsonArray -> {
                element.forEachIndexed { index, subElement ->
                    when (subElement) {
                        is JsonPrimitive -> {
                            if (subElement.isString) {
                                errorList.add(DRFError(field = currentPath, message = subElement.content))
                            }
                        }
                        is JsonObject -> {
                            val arrayPath = if (currentPath != null) "$currentPath[$index]" else "[$index]"
                            extractErrors(subElement, arrayPath, errorList, depth + 1)
                        }

                        else -> {
                            val arrayPath = if (currentPath != null) "$currentPath[$index]" else "[$index]"
                            extractErrors(subElement, arrayPath, errorList, depth + 1)
                        }
                    }
                }
            }

            is JsonPrimitive -> {
                if (element.isString) {
                    errorList.add(DRFError(field = currentPath, message = element.content))
                }
            }
        }
    }
}
