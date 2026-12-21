package de.kitshn.taste

import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.TandoorCredentials
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.runTest
import org.junit.AssumptionViolatedException
import kotlin.random.Random
import kotlin.time.Duration.Companion.minutes

/**
 * Connection to the Tandoor instance started by `e2e/taste/up.sh`.
 *
 * Every Taste test goes through kitshn's real [TandoorClient] (same login flow,
 * same routes, same models as the app), so a failing test points at the exact
 * endpoint or field that changed in Tandoor.
 */
object TasteTandoor {
    val url: String = System.getenv("TASTE_URL") ?: "http://localhost:8090"

    const val USERNAME = "taste"
    const val PASSWORD = "taste"

    /** Signs in the same way onboarding does; `null` if Tandoor rejected the credentials. */
    suspend fun signIn(username: String = USERNAME, password: String = PASSWORD): TandoorClient? {
        val credentials = TandoorCredentials(instanceUrl = url, username = username, password = password)
        val cookie = TandoorClient(credentials).allAuth.login() ?: return null
        credentials.cookie = cookie
        return TandoorClient(credentials)
    }

    /** Signed-in client shared by all tests. */
    val client: TandoorClient by lazy {
        runBlocking { signIn() }
            ?: error("Could not sign in to Tandoor at $url as '$USERNAME' — did you run e2e/taste/up.sh?")
    }
}

private val serverVersion: KotlinVersion? by lazy {
    val version = runBlocking { TasteTandoor.client.serverSettings.current().version }
    Regex("""(\d+)\.(\d+)\.(\d+)""").matchEntire(version)?.destructured
        ?.let { (major, minor, patch) -> KotlinVersion(major.toInt(), minor.toInt(), patch.toInt()) }
}

/**
 * Runs [block], but reports a failure as *skipped* when the server is a Tandoor version
 * with a known bug kitshn cannot work around. Once Tandoor fixes the bug (or on other
 * versions), the test counts normally again.
 */
suspend fun <T> knownTandoorBug(
    description: String,
    affected: (KotlinVersion) -> Boolean,
    block: suspend () -> T,
): T {
    val version = serverVersion
    if(version == null || !affected(version)) return block()

    try {
        return block()
    } catch(e: Throwable) {
        if(e is AssumptionViolatedException) throw e
        throw AssumptionViolatedException("Known Tandoor $version bug: $description (${e.message?.lineSequence()?.first()})")
    }
}

/** Names are unique per run so the suite can be re-run against the same server. */
fun tasteName(prefix: String) = "$prefix ${Random.nextInt(100_000, 999_999)}"

/** [runTest] with a timeout suited for real network calls. */
fun taste(block: suspend TandoorClient.() -> Unit): TestResult =
    runTest(timeout = 2.minutes) { TasteTandoor.client.block() }
