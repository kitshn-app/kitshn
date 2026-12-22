@file:OptIn(ExperimentalTime::class)

package de.kitshn.repo

import androidx.sqlite.SQLiteException
import de.kitshn.api.tandoor.TandoorApiException
import de.kitshn.db.dao.RepoMetaDao
import de.kitshn.db.entity.RepoMetaEntity
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.ExperimentalTime

private class InMemoryRepoMetaDao : RepoMetaDao {
    val entries = mutableMapOf<String, RepoMetaEntity>()

    override suspend fun upsert(meta: RepoMetaEntity) {
        entries[meta.repoName] = meta
    }

    override suspend fun get(repoName: String): RepoMetaEntity? = entries[repoName]

    override suspend fun deleteAll() = entries.clear()
}

private class FakeRepo(
    dao: RepoMetaDao,
    override val reconcileCapabilities: Set<ReconcileCapability> = emptySet(),
    override val bucketedPageSize: Int = 50,
) : SyncableRepo(dao, reconcileInterval = 48.hours) {

    override val repoMetaName = "fake"

    var fullReconciles = 0
    val bucketCursors = mutableListOf<Int>()

    var result: ReconcileResult? = ReconcileResult()
    var failWith: Exception? = null

    override suspend fun performFullReconcile(): ReconcileResult? {
        fullReconciles++
        failWith?.let { throw it }
        return result
    }

    override suspend fun performBucketReconcile(
        strategy: ReconcileStrategy.Bucketed,
        cursorPage: Int
    ): ReconcileResult? {
        bucketCursors.add(cursorPage)
        failWith?.let { throw it }
        return result
    }
}

class SyncableRepoTest {

    private val dao = InMemoryRepoMetaDao()

    private fun now() = Clock.System.now().toEpochMilliseconds()

    private fun seedMeta(
        reconciledAgo: Duration? = null,
        recentDeltaItemCount: Int = -1,
        cursorPage: Int = 1,
        cursorPageSize: Int? = null,
    ) {
        dao.entries["fake"] = RepoMetaEntity(
            repoName = "fake",
            lastReconciledAt = reconciledAgo?.let { now() - it.inWholeMilliseconds } ?: 0L,
            recentDeltaItemCount = recentDeltaItemCount,
            cursorPage = cursorPage,
            cursorPageSize = cursorPageSize,
        )
    }

    // -- interval gating

    @Test
    fun firstReconcileRunsFullAndStoresTimestamp() = runTest {
        val repo = FakeRepo(dao)
        val before = now()

        repo.reconcile()

        assertEquals(1, repo.fullReconciles)
        val meta = assertNotNull(dao.entries["fake"])
        assertTrue(meta.lastReconciledAt >= before)
    }

    @Test
    fun reconcileIsSkippedWithinInterval() = runTest {
        val repo = FakeRepo(dao)
        repo.reconcile()
        repo.reconcile()
        assertEquals(1, repo.fullReconciles)
    }

    @Test
    fun reconcileRunsAgainAfterInterval() = runTest {
        seedMeta(reconciledAgo = 49.hours, recentDeltaItemCount = 3)
        val repo = FakeRepo(dao)

        repo.reconcile()

        assertEquals(1, repo.fullReconciles)
    }

    @Test
    fun stableDataDoublesReconcileInterval() = runTest {
        // no recent changes -> interval is 2 * 48h
        seedMeta(reconciledAgo = 49.hours, recentDeltaItemCount = 0)
        FakeRepo(dao).also { it.reconcile() }.let { assertEquals(0, it.fullReconciles) }

        seedMeta(reconciledAgo = 97.hours, recentDeltaItemCount = 0)
        FakeRepo(dao).also { it.reconcile() }.let { assertEquals(1, it.fullReconciles) }
    }

    @Test
    fun interactiveReconcileBypassesInterval() = runTest {
        val repo = FakeRepo(dao)
        repo.reconcile()
        repo.reconcileInteractive()

        assertEquals(2, repo.fullReconciles)
        assertFalse(repo.isSyncing.value)
    }

    @Test
    fun syncUsesReconcileGating() = runTest {
        val repo = FakeRepo(dao)
        repo.sync()
        repo.sync()

        assertEquals(1, repo.fullReconciles)
        assertFalse(repo.isSyncing.value)
    }

    // -- strategy selection

    @Test
    fun bucketedCapabilityIsIgnoredForSmallDatasets() = runTest {
        val repo = FakeRepo(dao, reconcileCapabilities = setOf(ReconcileCapability.Bucketed))
        repo.datasetSize = DatasetSize.FEW

        repo.reconcile()

        assertEquals(1, repo.fullReconciles)
        assertTrue(repo.bucketCursors.isEmpty())
    }

    @Test
    fun largeDatasetsAdvanceBucketCursor() = runTest {
        seedMeta(cursorPage = 3, cursorPageSize = 50)
        val repo = FakeRepo(dao, reconcileCapabilities = setOf(ReconcileCapability.Bucketed))
        repo.datasetSize = DatasetSize.MANY
        repo.result = ReconcileResult(nextPage = 4)

        repo.reconcile()

        assertEquals(listOf(3), repo.bucketCursors)
        assertEquals(0, repo.fullReconciles)
        val meta = dao.entries.getValue("fake")
        assertEquals(4, meta.cursorPage)
        assertEquals(50, meta.cursorPageSize)
    }

    @Test
    fun bucketCursorResetsWhenPageSizeChanges() = runTest {
        // cursor was advanced with pageSize 200, repo now uses 50
        seedMeta(cursorPage = 7, cursorPageSize = 200)
        val repo = FakeRepo(dao, reconcileCapabilities = setOf(ReconcileCapability.Bucketed))
        repo.datasetSize = DatasetSize.MANY
        repo.result = ReconcileResult(nextPage = 2)

        repo.reconcile()

        assertEquals(listOf(1), repo.bucketCursors)
        assertEquals(50, dao.entries.getValue("fake").cursorPageSize)
    }

    // -- failures

    @Test
    fun requestErrorsAreSwallowedAndMetaIsUntouched() = runTest {
        val repo = FakeRepo(dao)
        repo.failWith = TandoorApiException.Network(TandoorApiException.Network.Kind.UNREACHABLE, IOException("offline"))

        repo.reconcile()
        repo.reconcileInteractive()

        assertEquals(2, repo.fullReconciles)
        assertNull(dao.entries["fake"])
        assertFalse(repo.isSyncing.value)
    }

    private suspend fun reportedSyncFailures(failure: Exception): List<TandoorApiException> {
        val reported = mutableListOf<TandoorApiException>()
        SyncableRepo.onSyncFailure = { reported.add(it) }
        try {
            val repo = FakeRepo(dao)
            repo.failWith = failure
            repo.reconcileInteractive()
        } finally {
            SyncableRepo.onSyncFailure = null
        }
        return reported
    }

    private fun http(status: HttpStatusCode) =
        TandoorApiException.Http(status, HttpMethod.Get, "/api/food/")

    @Test
    fun expiredSignInDuringSyncIsReported() = runTest {
        assertEquals(1, reportedSyncFailures(http(HttpStatusCode.Unauthorized)).size)
        assertEquals(1, reportedSyncFailures(http(HttpStatusCode.Forbidden)).size)
    }

    @Test
    fun serverErrorsAndUnreadableResponsesDuringSyncAreReported() = runTest {
        assertEquals(1, reportedSyncFailures(http(HttpStatusCode.InternalServerError)).size)
        assertEquals(1, reportedSyncFailures(TandoorApiException.Parse(IllegalStateException())).size)
    }

    @Test
    fun beingOfflineOrOtherRefusalsDuringSyncAreOnlyLogged() = runTest {
        val offline = TandoorApiException.Network(TandoorApiException.Network.Kind.UNREACHABLE, IOException("offline"))
        assertTrue(reportedSyncFailures(offline).isEmpty())
        assertTrue(reportedSyncFailures(http(HttpStatusCode.NotFound)).isEmpty())
    }

    @Test
    fun localDatabaseErrorsAreReportedInsteadOfThrown() = runTest {
        val reported = mutableListOf<SQLiteException>()
        SyncableRepo.onLocalDatabaseError = { reported.add(it) }
        try {
            val repo = FakeRepo(dao)
            repo.failWith = SQLiteException("UNIQUE constraint failed: unit.name")

            repo.sync()
            repo.reconcile()
            repo.reconcileInteractive()

            assertEquals(3, reported.size)
            assertNull(dao.entries["fake"])
            assertFalse(repo.isSyncing.value)
        } finally {
            SyncableRepo.onLocalDatabaseError = null
        }
    }

    @Test
    fun nullResultDoesNotUpdateMeta() = runTest {
        val repo = FakeRepo(dao)
        repo.result = null

        repo.reconcile()

        assertNull(dao.entries["fake"])
    }

    // -- item-level rate limit

    @Test
    fun itemSyncIntervalIsTrackedPerItem() {
        val repo = FakeRepo(dao)
        assertFalse(repo.withinItemSyncInterval(1))

        repo.markItemSynced(1)

        assertTrue(repo.withinItemSyncInterval(1))
        assertFalse(repo.withinItemSyncInterval(2))
    }
}
