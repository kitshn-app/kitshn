package de.kitshn.taste

import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.TandoorCredentials
import de.kitshn.api.tandoor.delete
import de.kitshn.api.tandoor.postObject
import de.kitshn.version.TandoorServerVersionCompatibility
import de.kitshn.version.TandoorServerVersionCompatibilityState
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Onboarding: reaching the server, signing in, and the account/space info shown afterwards. */
class ConnectionTaste {

    @Test
    fun serverIsReachableWithoutAuth() = runTest {
        val anonymous = TandoorClient(TandoorCredentials(TasteTandoor.url))
        assertTrue(anonymous.testConnection(ignoreAuth = true))
    }

    @Test
    fun signInWithValidCredentials() = runTest {
        val client = assertNotNull(TasteTandoor.signIn())
        assertTrue(client.testConnection(ignoreAuth = false))
        assertTrue(client.credentials.cookie!!.contains("sessionid="))
    }

    @Test
    fun signInWithWrongPasswordIsRejected() = runTest {
        assertNull(TasteTandoor.signIn(password = "wrong"))
    }

    @Test
    fun serverVersionIsInCompatibilityList() = taste {
        val version = serverSettings.current().version
        assertTrue(version.isNotBlank())

        // development builds (e.g. the `develop` image) report a commit hash instead of a release
        if(!Regex("""\d+\.\d+\.\d+""").matches(version)) {
            println("Tandoor development build '$version' — skipping compatibility classification")
            return@taste
        }

        // new Tandoor minor releases show "Compatibility unknown" until they are added to the list
        val state = TandoorServerVersionCompatibility.getCompatibilityStateOfVersion(version)
        println("Tandoor $version → kitshn compatibility: $state")
        assertNotEquals(
            TandoorServerVersionCompatibilityState.UNKNOWN, state,
            "Tandoor $version is not in TandoorServerVersionCompatibility yet, so users see " +
                    "\"Compatibility unknown\". If the other Taste tests pass, add it as FULL_COMPATIBILITY " +
                    "(see e2e/taste/README.md)."
        )
    }

    @Test
    fun currentUserAndSpace() = taste {
        val me = assertNotNull(user.get())
        assertEquals(TasteTandoor.USERNAME, me.username)
        assertTrue(user.getUsers().any { it.id == me.id })

        val space = space.current()
        assertEquals("taste", space.name)
        assertTrue(this.space.list().results.any { it.id == space.id })

        userPreference.fetch()
    }

    @Test
    fun switchSpace() = taste {
        // up.sh gives the user a second, inactive space
        val spaces = space.listAll().results
        val home = space.current()
        val other = spaces.firstOrNull { it.name == "taste-second" }
        assertNotNull(other, "second space missing: ${spaces.map { it.name }}")

        try {
            space.switch(other.id)
            assertEquals(other.id, space.current().id)
        } finally {
            space.switch(home.id)
        }
        assertEquals(home.id, space.current().id)
    }

    @Test
    fun aiProviders() = taste {
        // providers are configured in Tandoor's admin; kitshn only lists them
        val name = tasteName("Taste AI")
        val id = postObject("/ai-provider/", buildJsonObject {
            put("name", name)
            put("description", "no real key")
            put("api_key", "none")
            put("model_name", "none")
            put("url", "")
        })["id"]!!.jsonPrimitive.int
        try {
            val provider = aiProvider.fetch().firstOrNull { it.id == id }
            assertNotNull(provider, "provider not listed")
            assertEquals(name, provider.name)
        } finally {
            delete("/ai-provider/$id/")
        }
    }
}
