package com.github.kallyas.model

/**
 * A normalized error extracted from a Django REST Framework error response.
 *
 * @property field The field path associated with this error, for example `email`,
 * `author.bio`, or `items[1].quantity`. A `null` field indicates a global error,
 * `non_field_errors`, or a generic API exception such as `{"detail": "..."}`.
 * @property message The human-readable message returned by the backend.
 */
data class DRFError(
    val field: String?,
    val message: String
)

