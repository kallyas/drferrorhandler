package com.github.kallyas.model

/**
 * A parsed DRF error response.
 *
 * This container is intentionally small, so it can be used directly from Android,
 * desktop JVM, or server-side Kotlin clients without depending on a specific UI framework.
 *
 * @property errors The flattened list of field and global errors in traversal order.
 */
data class DRFErrorResponse(
    val errors: List<DRFError>
) {
    /** Returns `true` when at least one error was parsed. */
    val hasErrors: Boolean get() = errors.isNotEmpty()

    /** Returns all errors that exactly match [field], such as `email` or `items[0].name`. */
    fun getErrorsForField(field: String): List<DRFError> = errors.filter { it.field == field }

    /** Returns errors that are not associated with one specific field. */
    val globalErrors: List<DRFError> get() = errors.filter { it.field == null }
}
