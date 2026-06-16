package com.github.kallyas.drferrorhandler

import com.github.kallyas.DRFErrorHandler
import com.github.kallyas.model.DRFError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DRFErrorHandlerTest {

    @Test
    fun `test nested object field errors parse correctly`() {
        val json = """
            {
                "author": {
                    "email": ["Enter a valid email address."]
                }
            }
        """.trimIndent()

        val response = DRFErrorHandler.parse(json)

        assertEquals(1, response.errors.size)
        assertEquals("author.email", response.errors[0].field)
        assertEquals("Enter a valid email address.", response.errors[0].message)
    }

    @Test
    fun `test Python ErrorDetail elements are sanitized and parsed`() {
        val rawDRFError = """
            {
                "recipients": [
                    {"name": [ErrorDetail("This field is required.", code="required")]}
                ]
            }
        """.trimIndent()

        val response = DRFErrorHandler.parse(rawDRFError)

        assertEquals(1, response.errors.size)
        assertEquals("recipients[0].name", response.errors[0].field)
        assertEquals("This field is required.", response.errors[0].message)
    }

    @Test
    fun `test Python ErrorDetail elements with single quotes are sanitized and parsed`() {
        val rawDRFError = """
            {
                "status": [ErrorDetail('Invalid status.', code='invalid_choice')]
            }
        """.trimIndent()

        val response = DRFErrorHandler.parse(rawDRFError)

        assertErrors(
            listOf(DRFError("status", "Invalid status.")),
            response.errors
        )
    }

    @Test
    fun `test Python ErrorDetail messages with quotes are sanitized safely`() {
        val rawDRFError = """
            {
                "name": [ErrorDetail("Use \"quoted\" value.", code="invalid")]
            }
        """.trimIndent()

        val response = DRFErrorHandler.parse(rawDRFError)

        assertEquals(1, response.errors.size)
        assertEquals("name", response.errors[0].field)
        assertEquals("""Use "quoted" value.""", response.errors[0].message)
    }

    @Test
    fun `test Python ErrorDetail messages with escaped whitespace are decoded`() {
        val rawDRFError = """
            {
                "notes": [ErrorDetail("Line one\nLine two\tTabbed", code="invalid")]
            }
        """.trimIndent()

        val response = DRFErrorHandler.parse(rawDRFError)

        assertErrors(
            listOf(DRFError("notes", "Line one\nLine two\tTabbed")),
            response.errors
        )
    }

    @Test
    fun `test generic api exceptions return null field`() {
        val json = """{"detail": "Authentication credentials were not provided."}"""

        val response = DRFErrorHandler.parse(json)

        assertEquals(1, response.errors.size)
        assertNull(response.errors[0].field)
        assertEquals("Authentication credentials were not provided.", response.errors[0].message)
    }

    @Test
    fun `test detail arrays return global errors`() {
        val json = """{"detail": ["Token is invalid.", "Token has expired."]}"""

        val response = DRFErrorHandler.parse(json)

        assertErrors(
            listOf(
                DRFError(null, "Token is invalid."),
                DRFError(null, "Token has expired.")
            ),
            response.errors
        )
    }

    @Test
    fun `test top level non field errors return global errors`() {
        val json = """{"non_field_errors": ["Unable to log in with provided credentials."]}"""

        val response = DRFErrorHandler.parse(json)

        assertErrors(
            listOf(DRFError(null, "Unable to log in with provided credentials.")),
            response.errors
        )
    }

    @Test
    fun `test nested non field errors stay attached to their parent path`() {
        val json = """
            {
                "profile": {
                    "non_field_errors": ["Start date must be before end date."]
                }
            }
        """.trimIndent()

        val response = DRFErrorHandler.parse(json)

        assertErrors(
            listOf(DRFError("profile", "Start date must be before end date.")),
            response.errors
        )
    }

    @Test
    fun `test simple form validation error`() {
        val json = """
            {
                "title": ["This field is required."],
                "description": ["This field is required."]
            }
        """.trimIndent()

        val response = DRFErrorHandler.parse(json)

        assertEquals(2, response.errors.size)
        assertEquals("title", response.errors[0].field)
        assertEquals("This field is required.", response.errors[0].message)
        assertEquals("description", response.errors[1].field)
        assertEquals("This field is required.", response.errors[1].message)
    }

    @Test
    fun `test multiple messages for one field are preserved`() {
        val json = """
            {
                "password": [
                    "This password is too short.",
                    "This password is too common."
                ]
            }
        """.trimIndent()

        val response = DRFErrorHandler.parse(json)

        assertErrors(
            listOf(
                DRFError("password", "This password is too short."),
                DRFError("password", "This password is too common.")
            ),
            response.errors
        )
    }

    @Test
    fun `test field level string errors are parsed`() {
        val json = """{"email": "Enter a valid email address."}"""

        val response = DRFErrorHandler.parse(json)

        assertErrors(
            listOf(DRFError("email", "Enter a valid email address.")),
            response.errors
        )
    }

    @Test
    fun `test simple list validation error`() {
        val json = """
            [
                {},
                {"title": ["This field is required."]}
            ]
        """.trimIndent()
        val response = DRFErrorHandler.parse(json)
        assertEquals(1, response.errors.size)
        // Corrected path to include array index
        assertEquals("[1].title", response.errors[0].field)
        assertEquals("This field is required.", response.errors[0].message)
    }

    @Test
    fun `test complex nested object validation error`() {
        val json = """
            {
                "experience": [
                    {},
                    {},
                    {"position": ["This field is required."], "employer": ["This field is required."]}
                ]
            }
        """.trimIndent()

        val response = DRFErrorHandler.parse(json)
        assertEquals(2, response.errors.size)
        assertEquals("experience[2].position", response.errors[0].field)
        assertEquals("This field is required.", response.errors[0].message)
        assertEquals("experience[2].employer", response.errors[1].field)
        assertEquals("This field is required.", response.errors[1].message)
    }

    @Test
    fun `test deeply nested list serializer validation error`() {
        val json = """
            {
                "orders": [
                    {
                        "items": [
                            {},
                            {"quantity": ["Ensure this value is greater than or equal to 1."]}
                        ]
                    }
                ]
            }
        """.trimIndent()

        val response = DRFErrorHandler.parse(json)

        assertErrors(
            listOf(DRFError("orders[0].items[1].quantity", "Ensure this value is greater than or equal to 1.")),
            response.errors
        )
    }

    @Test
    fun `test top level array of string errors returns global errors`() {
        val json = """["Expected a list of items but got type \"dict\"."]"""

        val response = DRFErrorHandler.parse(json)

        assertErrors(
            listOf(DRFError(null, """Expected a list of items but got type "dict".""")),
            response.errors
        )
    }

    @Test
    fun `test top level string error returns global error`() {
        val json = """"Service unavailable.""""

        val response = DRFErrorHandler.parse(json)

        assertErrors(
            listOf(DRFError(null, "Service unavailable.")),
            response.errors
        )
    }

    @Test
    fun `test mixed list payload preserves primitive parent path and object index path`() {
        val json = """
            {
                "items": [
                    "Expected a dictionary of items.",
                    {"name": ["This field is required."]}
                ]
            }
        """.trimIndent()

        val response = DRFErrorHandler.parse(json)

        assertErrors(
            listOf(
                DRFError("items", "Expected a dictionary of items."),
                DRFError("items[1].name", "This field is required.")
            ),
            response.errors
        )
    }

    @Test
    fun `test empty objects and empty arrays do not produce errors`() {
        val json = """
            {
                "empty_object": {},
                "empty_array": [],
                "nested": {
                    "empty": []
                }
            }
        """.trimIndent()

        val response = DRFErrorHandler.parse(json)

        assertEquals(emptyList(), response.errors)
    }

    @Test
    fun `test null boolean and numeric values are ignored`() {
        val json = """
            {
                "count": 3,
                "active": false,
                "metadata": null,
                "name": ["This field is required."]
            }
        """.trimIndent()

        val response = DRFErrorHandler.parse(json)

        assertErrors(
            listOf(DRFError("name", "This field is required.")),
            response.errors
        )
    }

    @Test
    fun `test malformed json returns original payload as global fallback`() {
        val json = """{"email": ["This field is required.""""

        val response = DRFErrorHandler.parse(json)

        assertErrors(
            listOf(DRFError(null, json)),
            response.errors
        )
    }

    @Test
    fun `test Django debug 500 html response returns title as global fallback`() {
        val html = """
            <!doctype html>
            <html lang="en">
                <head>
                    <title>OperationalError at /api/orders/</title>
                </head>
                <body>
                    <h1>OperationalError</h1>
                    <pre>database is locked</pre>
                </body>
            </html>
        """.trimIndent()

        val response = DRFErrorHandler.parse(html)

        assertErrors(
            listOf(DRFError(null, "OperationalError at /api/orders/")),
            response.errors
        )
    }

    @Test
    fun `test Django debug 404 html response decodes title entities`() {
        val html = """
            <html>
                <head>
                    <title>Page not found at /api/items/&lt;missing&gt;/</title>
                </head>
                <body>
                    <h1>Page not found</h1>
                </body>
            </html>
        """.trimIndent()

        val response = DRFErrorHandler.parse(html)

        assertErrors(
            listOf(DRFError(null, "Page not found at /api/items/<missing>/")),
            response.errors
        )
    }

    @Test
    fun `test html response without title returns normalized body text`() {
        val html = """
            <body>
                <h1>Server Error</h1>
                <p>Something &amp; another thing failed.</p>
            </body>
        """.trimIndent()

        val response = DRFErrorHandler.parse(html)

        assertErrors(
            listOf(DRFError(null, "Server Error Something & another thing failed.")),
            response.errors
        )
    }

    @Test
    fun `test long html fallback is capped`() {
        val html = "<body>${"A".repeat(1_500)}</body>"

        val response = DRFErrorHandler.parse(html)

        assertEquals(1, response.errors.size)
        assertNull(response.errors[0].field)
        assertEquals(1_003, response.errors[0].message.length)
        assertEquals(true, response.errors[0].message.endsWith("..."))
    }

    @Test
    fun `test deeply nested payload returns bounded error instead of recursing forever`() {
        val json = buildString {
            repeat(105) { index ->
                append("""{"level$index":""")
            }
            append("""["Too deep."]""")
            repeat(105) {
                append("}")
            }
        }

        val response = DRFErrorHandler.parse(json)

        assertEquals(1, response.errors.size)
        assertEquals("Error response is too deeply nested.", response.errors[0].message)
    }

    @Test
    fun `test blank payload returns unknown global fallback`() {
        val response = DRFErrorHandler.parse("   ")

        assertErrors(
            listOf(DRFError(null, "An unknown error occurred.")),
            response.errors
        )
    }

    @Test
    fun `test response convenience helpers`() {
        val response = DRFErrorHandler.parse(
            """
            {
                "email": ["Enter a valid email address."],
                "non_field_errors": ["Unable to submit form."]
            }
            """.trimIndent()
        )

        assertEquals(true, response.hasErrors)
        assertErrors(
            listOf(DRFError("email", "Enter a valid email address.")),
            response.getErrorsForField("email")
        )
        assertErrors(
            listOf(DRFError(null, "Unable to submit form.")),
            response.globalErrors
        )
    }

    private fun assertErrors(expected: List<DRFError>, actual: List<DRFError>) {
        assertEquals(expected, actual)
    }
}
