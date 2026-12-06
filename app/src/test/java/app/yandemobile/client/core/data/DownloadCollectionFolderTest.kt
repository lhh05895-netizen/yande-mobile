package app.yandemobile.client.core.data

import app.yandemobile.client.core.database.dao.CollectionCount
import app.yandemobile.client.core.database.dao.DownloadCollectionDao
import app.yandemobile.client.core.database.entity.DownloadCollectionEntity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The "save into a folder that already exists" path.
 *
 * The behaviour worth pinning down is not that a column round-trips — Room covers that —
 * but which directory a download is told to write into, and what happens when two
 * collections are pointed at the same one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadCollectionFolderTest {

    private val dispatcher = StandardTestDispatcher()

    @Test
    fun `an explicit folder wins over the name-derived directory`() = runTest(dispatcher) {
        val dao = FakeCollectionDao()
        val repository = DownloadCollectionRepository(dao, dispatcher)

        val id = repository.createCollection("微信相册", folderPath = "WeChat").getOrThrow()

        // The collection is named in Chinese; the folder keeps the name it already had.
        // Reading `storageName` here would write into a directory nobody asked for.
        assertEquals("WeChat", repository.storageNameOf(id))
    }

    @Test
    fun `no folder means the directory still follows the name`() = runTest(dispatcher) {
        val dao = FakeCollectionDao()
        val repository = DownloadCollectionRepository(dao, dispatcher)

        val id = repository.createCollection("壁纸/夏天").getOrThrow()

        // Unchanged from before this feature existed: the name is sanitised into a path.
        assertEquals("壁纸 夏天", repository.storageNameOf(id))
        assertNull(dao.findById(id)?.folderPath)
    }

    @Test
    fun `a folder already driving a collection is refused`() = runTest(dispatcher) {
        val dao = FakeCollectionDao()
        val repository = DownloadCollectionRepository(dao, dispatcher)

        repository.createCollection("第一个", folderPath = "wallpaper").getOrThrow()
        val second = repository.createCollection("第二个", folderPath = "wallpaper")

        // Two collections in one directory would merge their files in the album, with no
        // way to tell which download came from which collection.
        assertTrue(second.exceptionOrNull() is CollectionError.FolderAlreadyUsed)
        assertEquals(1, dao.all().size)
    }

    @Test
    fun `reusing a folder freed by a deletion is allowed`() = runTest(dispatcher) {
        val dao = FakeCollectionDao()
        val repository = DownloadCollectionRepository(dao, dispatcher)

        val first = repository.createCollection("旧的", folderPath = "screenshots").getOrThrow()
        repository.deleteCollection(first).getOrThrow()

        val second = repository.createCollection("新的", folderPath = "screenshots")

        assertTrue(second.isSuccess)
    }

    @Test
    fun `the default collection still resolves to its fixed album`() = runTest(dispatcher) {
        val dao = FakeCollectionDao()
        val repository = DownloadCollectionRepository(dao, dispatcher)

        assertEquals(
            DownloadCollectionEntity.DEFAULT_STORAGE_NAME,
            repository.storageNameOf(DownloadCollectionEntity.DEFAULT_COLLECTION_ID),
        )
    }

    @Test
    fun `an unknown collection falls back to the default album`() = runTest(dispatcher) {
        val dao = FakeCollectionDao()
        val repository = DownloadCollectionRepository(dao, dispatcher)

        // A row can disappear between enqueue and completion; the write must still land
        // somewhere real rather than in `Pictures/null`.
        assertEquals(
            DownloadCollectionEntity.DEFAULT_STORAGE_NAME,
            repository.storageNameOf(9_999L),
        )
    }

    @Test
    fun `a folder name that would escape Pictures is rejected`() {
        // Picked values come from the filesystem, so they are validated rather than
        // rewritten: rewriting would point the collection at a folder that does not exist.
        assertNull(DownloadCollectionRepository.sanitizeFolderPath("../etc"))
        assertNull(DownloadCollectionRepository.sanitizeFolderPath("a/b"))
        assertNull(DownloadCollectionRepository.sanitizeFolderPath("a\\b"))
        assertNull(DownloadCollectionRepository.sanitizeFolderPath(""))
        assertNull(DownloadCollectionRepository.sanitizeFolderPath(".."))
    }

    @Test
    fun `an ordinary gallery folder name is accepted unchanged`() {
        assertEquals("WeChat", DownloadCollectionRepository.sanitizeFolderPath("WeChat"))
        assertEquals("妹子", DownloadCollectionRepository.sanitizeFolderPath("妹子"))
        assertEquals(
            "com.baidu.input_oppo",
            DownloadCollectionRepository.sanitizeFolderPath("com.baidu.input_oppo"),
        )
    }

    /**
     * Minimal in-memory stand-in for the DAO.
     *
     * Only the calls the repository makes on this path, so the test exercises the real
     * decision logic without a Room instance.
     */
    private class FakeCollectionDao : DownloadCollectionDao {
        private val rows = mutableListOf<DownloadCollectionEntity>()
        private var nextId = 1L

        override fun observeAll(): Flow<List<DownloadCollectionEntity>> = flowOf(rows.toList())

        override suspend fun all(): List<DownloadCollectionEntity> = rows.toList()

        override suspend fun findById(id: Long): DownloadCollectionEntity? =
            rows.firstOrNull { it.id == id }

        override suspend fun findByStorageName(storageName: String): DownloadCollectionEntity? =
            rows.firstOrNull { it.storageName == storageName }

        override suspend fun findByFolderPath(folderPath: String): DownloadCollectionEntity? =
            rows.firstOrNull { it.folderPath == folderPath }

        override fun observeCounts(): Flow<List<CollectionCount>> = flowOf(emptyList())

        override suspend fun insert(collection: DownloadCollectionEntity): Long {
            val id = nextId++
            rows += collection.copy(id = id)
            return id
        }

        override suspend fun rename(id: Long, name: String, storageName: String) {
            val index = rows.indexOfFirst { it.id == id }
            if (index >= 0) rows[index] = rows[index].copy(name = name, storageName = storageName)
        }

        override suspend fun moveAllToDefault(id: Long) = Unit

        override suspend fun deleteById(id: Long) {
            rows.removeAll { it.id == id }
        }
    }
}
