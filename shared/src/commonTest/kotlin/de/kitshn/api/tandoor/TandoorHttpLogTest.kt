package de.kitshn.api.tandoor

import io.ktor.http.Url
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class TandoorHttpLogTest {

    private val url = Url("https://tandoor.private.example/api/recipe/?query=secret+cake")
    private val cause = IOException("Unable to resolve host tandoor.private.example")

    @Test
    fun releaseLogsOnlyMethodPathStatusAndDuration() {
        assertEquals("→ GET /api/recipe/", TandoorHttpLog.request("GET", url, debug = false))
        assertEquals(
            "← 403 GET /api/recipe/ (88 ms)",
            TandoorHttpLog.response("GET", url, 403, 88, body = """{"detail":"secret"}""", debug = false)
        )
        assertEquals(
            "✕ GET /api/recipe/ (10003 ms): IOException",
            TandoorHttpLog.failure("GET", url, 10003, cause, debug = false)
        )
    }

    @Test
    fun releaseNeverContainsHostQueryBodyOrExceptionMessage() {
        val lines = listOf(
            TandoorHttpLog.request("GET", url, debug = false),
            TandoorHttpLog.response("GET", url, 500, 12, body = "secret body", debug = false),
            TandoorHttpLog.failure("GET", url, 12, cause, debug = false),
        )
        lines.forEach { line ->
            assertFalse(line.contains("tandoor.private.example"), line)
            assertFalse(line.contains("secret"), line)
        }
    }

    @Test
    fun debugAddsQueryBodyAndExceptionMessage() {
        assertEquals("→ GET /api/recipe/?query=secret+cake", TandoorHttpLog.request("GET", url, debug = true))
        assertEquals(
            """← 403 GET /api/recipe/?query=secret+cake (88 ms): {"detail":"nope"}""",
            TandoorHttpLog.response("GET", url, 403, 88, body = """{"detail":"nope"}""", debug = true)
        )
        assertEquals(
            "✕ GET /api/recipe/?query=secret+cake: IOException: Unable to resolve host tandoor.private.example",
            TandoorHttpLog.failure("GET", url, null, cause, debug = true)
        )
    }
}
