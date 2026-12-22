package de.kitshn.ui.view.settings

import de.kitshn.api.tandoor.TandoorApiException
import de.kitshn.api.tandoor.TandoorApiException.Network.Kind
import de.kitshn.ui.message.UserMessage
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.io.IOException
import kotlinx.serialization.SerializationException

/** A sample message for the debug menu, to check how each kind of error looks. */
internal class DebugUserMessage(
    val label: String,
    val description: String,
    val create: () -> UserMessage
)

internal val debugUserMessages = listOf(
    DebugUserMessage("Offline", "Snackbar · server unreachable") {
        UserMessage.ApiFailure(
            TandoorApiException.Network(Kind.UNREACHABLE, IOException("Unable to resolve host \"tandoor.example\""))
        )
    },
    DebugUserMessage("Timeout", "Snackbar · server didn't respond in time") {
        UserMessage.ApiFailure(TandoorApiException.Network(Kind.TIMEOUT, IOException("timeout")))
    },
    DebugUserMessage("Hint", "Snackbar · UserMessageException") {
        UserMessage.Hint("Recipe description has to be longer than three characters.")
    },
    DebugUserMessage("TLS", "Sheet · certificate problem") {
        UserMessage.ApiFailure(
            TandoorApiException.Network(
                Kind.TLS,
                IOException("CertPathValidatorException: Trust anchor for certification path not found.")
            )
        )
    },
    DebugUserMessage("No permission (403)", "Sheet · with Tandoor's detail") {
        UserMessage.ApiFailure(
            TandoorApiException.Http(
                HttpStatusCode.Forbidden, HttpMethod.Patch, "/api/recipe/12/",
                """{"detail":"You do not have permission to perform this action."}"""
            )
        )
    },
    DebugUserMessage("Refused (400), field errors", "Sheet · Django REST Framework field errors") {
        UserMessage.ApiFailure(
            TandoorApiException.Http(
                HttpStatusCode.BadRequest, HttpMethod.Post, "/api/shopping-list-entry/",
                """{"food":{"name":["Ensure this field has no more than 128 characters."]},"amount":["A valid number is required."]}"""
            )
        )
    },
    DebugUserMessage("Refused (400), no reason", "Sheet · empty response body") {
        UserMessage.ApiFailure(
            TandoorApiException.Http(HttpStatusCode.BadRequest, HttpMethod.Delete, "/api/recipe-book-entry/3/")
        )
    },
    DebugUserMessage("Server error (500)", "Sheet · with \"send report\"") {
        UserMessage.ApiFailure(
            TandoorApiException.Http(
                HttpStatusCode.InternalServerError, HttpMethod.Get, "/api/recipe/",
                "<html><body><h1>Server Error (500)</h1></body></html>"
            )
        )
    },
    DebugUserMessage("Unexpected response", "Sheet · parse error, with \"send report\"") {
        UserMessage.ApiFailure(
            TandoorApiException.Parse(
                SerializationException("Unexpected JSON token at offset 0: Expected start of the object '{', but had '<' instead")
            )
        )
    },
    DebugUserMessage("Background sync: signed out (401)", "Sheet · reported by a repo during sync") {
        UserMessage.ApiFailure(
            TandoorApiException.Http(
                HttpStatusCode.Unauthorized, HttpMethod.Get, "/api/food/",
                """{"detail":"Authentication credentials were not provided."}"""
            ),
            background = true
        )
    },
)
