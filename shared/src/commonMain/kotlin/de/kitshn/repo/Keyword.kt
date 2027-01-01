@file:OptIn(ExperimentalTime::class)

package de.kitshn.repo

import co.touchlab.kermit.Logger
import de.kitshn.AppDatabase
import de.kitshn.api.tandoor.TandoorApiException
import de.kitshn.db.entity.KeywordIdEntity
import de.kitshn.db.entity.RepoMetaEntity
import de.kitshn.session.TandoorSession
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.ExperimentalTime

private const val TAG = "KeywordRepo"
private const val META_NAME = "keyword"

/**
 * Keyword name → id lookups for the dynamic home page. Keywords stay on the server; only their
 * names and ids are kept in Room and refreshed as a whole once they're older than [maxAge]
 * (usually 1–3 requests). Room is deleted on sign-out, so ids of another server are never used.
 */
class KeywordRepo(
    db: AppDatabase,
    private val session: TandoorSession,
    private val maxAge: Duration = 3.days,
    private val retryAfterFailure: Duration = 1.minutes,
    private val clock: Clock = Clock.System,
) {

    private val dao = db.keywordIdDao()
    private val metaDao = db.repoMetaDao()

    // one refresh at a time; each home page section asks, only the first one should download
    private val mutex = Mutex()

    // not persisted: keeps the sections of one home page build from each retrying a failed download
    private var lastFailedAt: Long? = null

    /** Ids of the keywords named [names] (case-insensitive). Names the server doesn't know are left out. */
    suspend fun idsByNames(names: List<String>): List<Int> {
        refreshIfStale()

        val wanted = names.map { it.lowercase() }.distinct()
        val ids = dao.getByNames(wanted).associate { it.name to it.remoteId }
        return wanted.mapNotNull { ids[it] }
    }

    private suspend fun refreshIfStale() = mutex.withLock {
        val client = session.client ?: return@withLock
        val now = clock.now().toEpochMilliseconds()

        val lastRefreshedAt = metaDao.get(META_NAME)?.lastReconciledAt
        if(lastRefreshedAt != null && now - lastRefreshedAt < maxAge.inWholeMilliseconds) return@withLock
        lastFailedAt?.let { if(now - it < retryAfterFailure.inWholeMilliseconds) return@withLock }

        // all pages or nothing: if one fails, the previous ids stay and it's tried again later
        val keywords = try {
            client.keyword.listAll().results
        } catch(e: TandoorApiException) {
            Logger.w(e, tag = TAG) { "Couldn't refresh keywords" }
            lastFailedAt = now
            return@withLock
        }

        dao.replaceAll(keywords.map { KeywordIdEntity(name = it.name.lowercase(), remoteId = it.id) })
        metaDao.upsert(RepoMetaEntity(repoName = META_NAME, lastReconciledAt = now))
        lastFailedAt = null
    }
}
