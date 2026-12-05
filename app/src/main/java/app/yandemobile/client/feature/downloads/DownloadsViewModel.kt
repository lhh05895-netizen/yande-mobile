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
import app.yandemobile.client.core.data.DownloadRepository
import app.yandemobile.client.core.database.entity.DownloadEntity
import app.yandemobile.client.core.database.entity.DownloadStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
    val isLoading: Boolean = true,
    /** One-shot message for the snackbar. */
    val message: String? = null,
) {
    /**
     * The table split by tab, computed once per state rather than per read.
     *
     * The downloads table has no cap, and `active`, `done` and `failed` are each read two
     * or three times per composition (tab counts, the current tab's list, the toolbar).
     * Deriving them in the constructor makes that one partition pass instead of five full
     * scans of every row on each recomposition.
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

    val isEverythingEmpty: Boolean get() = items.isEmpty() && !isLoading
}

/**
 * Backs the downloads screen.
 *
 * The queue itself lives in the application scope; this ViewModel only observes the table
 * and forwards user intent, so navigating away never interrupts a transfer.
 */
class DownloadsViewModel(
    private val repository: DownloadRepository,
) : ViewModel() {

    private val message = MutableStateFlow<String?>(null)
    private val selectedTab = MutableStateFlow(DownloadTab.ACTIVE)

    val uiState: StateFlow<DownloadsUiState> = combine(
        repository.observeDownloads(),
        selectedTab,
        message,
    ) { items, tab, msg ->
        DownloadsUiState(
            items = items,
            selectedTab = tab,
            isLoading = false,
            message = msg,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
        initialValue = DownloadsUiState(),
    )

    init {
        // Re-adopts anything a previous process left half-done.
        viewModelScope.launch { repository.resumePending() }
    }

    fun selectTab(tab: DownloadTab) {
        selectedTab.value = tab
    }

    fun cancel(postId: Long) {
        repository.cancel(postId)
    }

    fun retry(postId: Long) {
        viewModelScope.launch {
            repository.retry(postId)
            message.value = "已重新加入队列"
        }
    }

    fun removeRecord(postId: Long) {
        viewModelScope.launch {
            repository.removeRecord(postId)
            message.value = "已从列表移除"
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
                DownloadsViewModel(app.container.downloadRepository)
            }
        }
    }
}
