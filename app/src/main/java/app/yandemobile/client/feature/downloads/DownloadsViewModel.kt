package app.yandemobile.client.feature.downloads

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.yandemobile.client.YandeApplication
import app.yandemobile.client.core.data.DownloadCollection
import app.yandemobile.client.core.data.DownloadCollectionRepository
import app.yandemobile.client.core.data.DownloadRepository
import app.yandemobile.client.core.data.FavoriteRepository
import app.yandemobile.client.core.data.SettingsRepository
import app.yandemobile.client.core.database.entity.DownloadCollectionEntity
import app.yandemobile.client.core.database.entity.DownloadEntity
import app.yandemobile.client.core.database.entity.DownloadKey
import app.yandemobile.client.core.database.entity.DownloadStatus
import app.yandemobile.client.core.util.DownloadedFileStore
import app.yandemobile.client.core.util.GalleryFolderScanner
import app.yandemobile.client.ui.components.PagerUiState
import app.yandemobile.client.ui.components.pageCountOf
import app.yandemobile.client.ui.components.pageOfIndex
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The three groups the screen shows, in the order a user cares about them. */
enum class DownloadTab(val label: String) {
    ACTIVE("进行中"),
    DONE("已完成"),
    FAILED("失败"),
}

data class DownloadsUiState(
    val items: List<DownloadEntity> = emptyList(),
    val selectedTab: DownloadTab = DownloadTab.ACTIVE,
    /** Every collection, default first. Always contains at least the default. */
    val collections: List<DownloadCollection> = emptyList(),
    val selectedCollectionId: Long = DownloadCollectionEntity.DEFAULT_COLLECTION_ID,
    /**
     * Collection a plain download tap files into.
     *
     * Distinct from [selectedCollectionId], which is just which bucket this screen is
     * browsing. Conflating them would silently re-target every future download as a side
     * effect of looking at a collection.
     */
    val defaultCollectionId: Long = DownloadCollectionEntity.DEFAULT_COLLECTION_ID,
    /**
     * Posts that are favourited, so a finished tile can show both badges.
     *
     * The downloads screen is where a user reviews what they kept; without this they had
     * to open a post to find out whether they had also favourited it.
     */
    val favoriteIds: Set<Long> = emptySet(),
    val isLoading: Boolean = true,
    /** One-shot message for the snackbar. */
    val message: String? = null,
    /**
     * Folders under `Pictures/` that already exist, offered when creating a collection.
     *
     * Empty until the picker is opened, because scanning the filesystem for a dialog the
     * user may never reach is work with no visible result.
     */
    val galleryFolders: List<String> = emptyList(),
    /** True while the folder list is being read, so the picker can show a spinner. */
    val isLoadingFolders: Boolean = false,
) {
    /**
     * The visible collection's rows split by tab, computed once per state rather than per
     * read.
     *
     * The downloads table has no cap, and `active`, `done` and `failed` are each read two
     * or three times per composition (tab counts, the current tab's list, the toolbar).
     * Deriving them in the constructor makes that one partition pass instead of five full
     * scans on each recomposition.
     */
    private val byTab: Map<DownloadTab, List<DownloadEntity>> =
        items.groupBy { row ->
            when (row.downloadStatus) {
                DownloadStatus.PENDING, DownloadStatus.RUNNING -> DownloadTab.ACTIVE
                DownloadStatus.DONE -> DownloadTab.DONE
                DownloadStatus.FAILED, DownloadStatus.CANCELLED -> DownloadTab.FAILED
            }
        }

    val active: List<DownloadEntity>
        get() = byTab[DownloadTab.ACTIVE].orEmpty()

    val done: List<DownloadEntity>
        get() = byTab[DownloadTab.DONE].orEmpty()

    val failed: List<DownloadEntity>
        get() = byTab[DownloadTab.FAILED].orEmpty()

    /** Rows for the selected tab. */
    val visible: List<DownloadEntity>
        get() = when (selectedTab) {
            DownloadTab.ACTIVE -> active
            DownloadTab.DONE -> done
            DownloadTab.FAILED -> failed
        }

    fun countOf(tab: DownloadTab): Int = when (tab) {
        DownloadTab.ACTIVE -> active.size
        DownloadTab.DONE -> done.size
        DownloadTab.FAILED -> failed.size
    }

    /** Name of the collection currently backing the screen, for the title. */
    val selectedCollectionName: String
        get() = collections.firstOrNull { it.id == selectedCollectionId }?.name
            ?: DownloadCollectionEntity.DEFAULT_DISPLAY_NAME

    /**
     * Every download, regardless of the selected collection.
     *
     * What the title counts. Using [items] instead would make the number change as the
     * user browses collections, which reads as downloads disappearing rather than as a
     * filter being applied.
     */
    val totalCount: Int
        get() = collections.sumOf { it.count }

    /**
     * True when this collection has nothing at all.
     *
     * Distinguished from "some other collection has downloads" so the empty state can say
     * which case the user is looking at — "you have downloads, just not here" is a very
     * different message from "you have never downloaded anything".
     */
    val isCollectionEmpty: Boolean get() = items.isEmpty() && !isLoading

    val hasAnyRecords: Boolean get() = collections.any { it.count > 0 }

    /**
     * Total pages the selected tab occupies.
     *
     * Derived from the rows this tab holds - downloads are entirely local, so there is no
     * server page concept and nothing to ask a count from. Rounds up, so the last page is a
     * real, reachable page even when it holds a single row.
     */
    val totalPages: Int get() = pageCountOf(visible.size)

    /**
     * Pager snapshot for the bar.
     *
     * @param visibleIndex first row on screen, supplied by the screen from its list/grid
     *   state so the number follows scrolling rather than only changing on a button press.
     */
    fun pagerState(visibleIndex: Int): PagerUiState {
        val page = pageOfIndex(visibleIndex)
        val total = totalPages
        return PagerUiState(
            currentPage = page,
            totalPages = total,
            hasPrevious = page > 1,
            hasNext = page < total,
            // Downloads are entirely local, so everything is already loaded and the last
            // page of the tab is the last page of the list.
            lastLoadedPage = total,
        )
    }
}

/**
 * Backs the downloads screen.
 *
 * The queue itself lives in the application scope; this ViewModel only observes the table
 * and forwards user intent, so navigating away never interrupts a transfer.
 *
 * The selected collection is persisted, not just held in memory: choosing "壁纸" and then
 * reopening the screen to find it back on the default collection would make the switcher
 * feel like it did not stick.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadsViewModel(
    private val repository: DownloadRepository,
    private val collections: DownloadCollectionRepository,
    private val favorites: FavoriteRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val message = MutableStateFlow<String?>(null)
    private val selectedTab = MutableStateFlow(DownloadTab.ACTIVE)

    /**
     * Which collection the screen is filtering by.
     *
     * A filter, not a query: the default collection is "everything", and a custom one
     * narrows that list in memory — the same shape the favourites folder strip uses.
     */
    private val selectedCollection = MutableStateFlow(
        DownloadCollectionEntity.DEFAULT_COLLECTION_ID
    )

    /**
     * Ids that are favourited, so a downloaded tile can show whether it is also saved.
     *
     * A plain set rather than the full favourite rows: this screen only needs one boolean
     * per tile, and the downloads table has no cap, so carrying whole Post objects here
     * would cost a lot of memory for a single bit per row.
     */
    private val favoriteIds = MutableStateFlow<Set<Long>>(emptySet())

        /** Existing `Pictures/` sub-folders, loaded on demand for the create dialog. */
    private val galleryFolders = MutableStateFlow<List<String>>(emptyList())
    private val isLoadingFolders = MutableStateFlow(false)

    /**
     * The gallery reconcile pass currently in flight, if any.
     *
     * Held as a job rather than a boolean so the guard releases itself the moment the pass
     * ends, whether it succeeded, threw or was cancelled with the ViewModel.
     */
    private var reconcileJob: Job = Job().apply { complete() }

    val uiState: StateFlow<DownloadsUiState> = combine(
        repository.observeDownloads(),
        selectedTab,
        message,
        collections.observeCollections(),
        selectedCollection,
    ) { allItems, tab, msg, allCollections, collectionId ->
        // A collection deleted on the management sheet can leave the selection pointing at
        // an id that no longer exists; fall back so the header never names a ghost.
        val stillExists = allCollections.any { it.id == collectionId }
        val effective = if (stillExists) {
            collectionId
        } else {
            DownloadCollectionEntity.DEFAULT_COLLECTION_ID
        }

        // The default collection is the pooled view: every download, whatever it is filed
        // under. That is what makes "down here, still shows up there" true.
        val items = if (effective == DownloadCollectionEntity.DEFAULT_COLLECTION_ID) {
            allItems
        } else {
            allItems.filter { it.collectionId == effective }
        }

        DownloadsUiState(
            items = items,
            selectedTab = tab,
            collections = allCollections,
            selectedCollectionId = effective,
            isLoading = false,
            message = msg,
        )
    }.combine(settings.downloadCollection) { state, stored ->
        // Validated against the live list so a deleted collection falls back to the built-in
        // one instead of the star pointing at nothing.
        val resolved = state.collections.firstOrNull { it.id == stored }?.id
            ?: DownloadCollectionEntity.DEFAULT_COLLECTION_ID
        state.copy(defaultCollectionId = resolved)
    }.combine(favoriteIds) { state, ids ->
        // Folded in as a separate combine because Kotlin's typed combine overloads stop at
        // five flows. Kept apart from the download rows on purpose: favouriting a post must
        // not re-partition the whole download list.
        state.copy(favoriteIds = ids)
    }.combine(galleryFolders) { state, folders ->
        state.copy(galleryFolders = folders)
    }.combine(isLoadingFolders) { state, loading ->
        state.copy(isLoadingFolders = loading)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = DownloadsUiState(),
    )

    init {
        // Adopt the persisted selection once, then stop listening: afterwards the flow is
        // driven by the user, and re-applying the stored value would fight a tap that just
        // changed it.
        viewModelScope.launch {
            settings.downloadCollection
                .distinctUntilChanged()
                .collect { stored ->
                    if (stored != selectedCollection.value) {
                        selectedCollection.value = stored
                    }
                }
        }

        // Favourite flags for the finished tiles. Watched rather than fetched on demand so
        // hearting a post elsewhere shows up here without leaving the screen — and so a
        // favourite dropped by the exclusive rule (rule 2) disappears from these tiles the
        // moment the download finishes.
        viewModelScope.launch {
            favorites.observeFavoriteIds().collect { favoriteIds.value = it }
        }

        // Safety net for the startup pass in AppContainer, which is what normally adopts
        // rows a killed process left behind. Kept because this screen is where the user
        // goes to look at a stuck download: if that first pass somehow did not run (a
        // container created before the application finished wiring, or a row that only
        // became PENDING later), opening this screen still recovers it. Idempotent - the
        // queue serialises concurrent calls and `start` refuses a job that is already live.
        viewModelScope.launch { repository.resumePending() }
    }

    fun selectTab(tab: DownloadTab) {
        selectedTab.value = tab
    }

    /** Switches which collection this screen browses. Does not change the default. */
    fun selectCollection(id: Long) {
        selectedCollection.value = id
    }

    /** Makes [id] the destination for plain download taps. */
    fun setDefaultCollection(id: Long) {
        viewModelScope.launch {
            settings.setDownloadCollection(id)
            message.value = "已设为默认下载集合"
        }
    }

    /**
     * Reads the folders already under `Pictures/`, for the create dialog's picker.
     *
     * Called when the picker opens rather than on construction: the list can change under
     * us (a new album appeared, the user deleted one) and a stale copy would offer a folder
     * that is gone.
     */
    fun refreshGalleryFolders() {
        viewModelScope.launch {
            isLoadingFolders.value = true
            // Folders already driving a collection are filtered out by the dialog rather
            // than here, so the list stays a plain description of what is on disk.
            galleryFolders.value = GalleryFolderScanner.listPicturesSubfolders()
            isLoadingFolders.value = false
        }
    }

    /**
     * Creates a collection.
     *
     * @param folderPath a folder under `Pictures/` the user picked from what already exists.
     *   Null keeps the previous behaviour: the directory follows the collection name.
     */
    fun createCollection(name: String, folderPath: String? = null) {
        viewModelScope.launch {
            collections.createCollection(name, folderPath)
                .onSuccess { id ->
                    // Switch to it *and* adopt it as the default. A collection created on
                    // this screen is plainly the one the user wants downloads to land in;
                    // leaving the default behind would send the very next tap elsewhere.
                    selectCollection(id)
                    settings.setDownloadCollection(id)
                    message.value = if (folderPath == null) {
                        "已创建集合「${name.trim()}」并设为默认"
                    } else {
                        "已创建集合「${name.trim()}」，保存到 Pictures/$folderPath"
                    }
                    // The folder just claimed is no longer a candidate for the next one.
                    if (folderPath != null) refreshGalleryFolders()
                }
                .onFailure { message.value = it.message ?: "创建失败" }
        }
    }

    fun renameCollection(id: Long, name: String) {
        viewModelScope.launch {
            collections.renameCollection(id, name)
                .onSuccess { message.value = "已重命名" }
                .onFailure { message.value = it.message ?: "重命名失败" }
        }
    }

    fun deleteCollection(id: Long) {
        viewModelScope.launch {
            collections.deleteCollection(id)
                .onSuccess {
                    if (selectedCollection.value == id) {
                        selectCollection(DownloadCollectionEntity.DEFAULT_COLLECTION_ID)
                    }
                    message.value = "已删除，其中的下载记录已移回默认集合"
                }
                .onFailure { message.value = it.message ?: "删除失败" }
        }
    }

    fun cancel(entity: DownloadEntity) {
        repository.cancel(entity.key)
    }

    fun retry(entity: DownloadEntity) {
        viewModelScope.launch {
            repository.retry(entity.key)
            message.value = "已重新加入队列"
        }
    }

    /**
     * Deletes a download from the app **and** from the phone.
     *
     * The message reports what actually happened to the file rather than claiming success
     * unconditionally: an image the user re-saved or moved is no longer ours to remove, and
     * silently pretending it was deleted would leave them believing the bytes were freed.
     */
    fun deleteDownload(entity: DownloadEntity) {
        viewModelScope.launch {
            message.value = when (repository.deleteDownload(entity)) {
                DownloadedFileStore.DeleteOutcome.DELETED -> "已删除下载"
                DownloadedFileStore.DeleteOutcome.NOT_PERMITTED ->
                    "已从列表移除，但文件无权删除，请到相册手动删除"

                DownloadedFileStore.DeleteOutcome.ALREADY_GONE -> "已从列表移除（文件已不存在）"
            }
        }
    }

    /**
     * Drops rows whose image has been deleted from the phone's gallery.
     *
     * Called when the screen opens. Android offers no callback for a deletion made outside
     * the app, so the two sides are reconciled at the one moment the mismatch is visible.
     * Silent on purpose when nothing changed — a message on every visit would train the user
     * to ignore it.
     */
    fun reconcileWithDevice() {
        // Collapses concurrent calls: the screen drives this from ON_START, which fires
        // again on every rotation and on any return from the background, and a second pass
        // would re-open every file while the first is still walking the table.
        if (!reconcileJob.isActive) {
            reconcileJob = viewModelScope.launch {
                val removed = repository.reconcileWithDevice()
                if (removed > 0) {
                    message.value = "已同步：$removed 张图片已在手机中删除"
                }
            }
        }
    }

    /**
     * Hands the saved file to whatever app can display it.
     *
     * Only the record is removable elsewhere; the file stays in the gallery, so opening it
     * goes through the system viewer rather than an in-app reader.
     */
    fun openInGallery(context: Context, entity: DownloadEntity) {
        if (entity.downloadStatus != DownloadStatus.DONE || entity.uri.isBlank()) {
            message.value = "文件尚未下载完成"
            return
        }

        val uri = runCatching { Uri.parse(entity.uri) }.getOrNull()
        if (uri == null) {
            message.value = "文件地址无效"
            return
        }

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "image/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val launched = runCatching { context.startActivity(intent) }.isSuccess
        if (!launched) {
            // The row outlives the file if the user deleted the image from their gallery.
            message.value = "图片可能已被删除"
        }
    }

    fun consumeMessage() {
        message.value = null
    }

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    as YandeApplication
                DownloadsViewModel(
                    repository = app.container.downloadRepository,
                    collections = app.container.downloadCollectionRepository,
                    favorites = app.container.favoriteRepository,
                    settings = app.container.settingsRepository,
                )
            }
        }
    }
}

/**
 * Stable identity for list keys now that a post can appear once per collection.
 *
 * A `String`, not a [DownloadKey], because Compose's lazy layouts write each item's key
 * into a `Bundle` for state restoration, and `Bundle` only accepts primitives, `String`
 * and `Parcelable`. A custom data class there throws `IllegalArgumentException` the moment
 * the grid first lays out — which is what made opening the finished tab crash.
 */
internal fun DownloadEntity.listKey(): String = "$postId@$collectionId"
