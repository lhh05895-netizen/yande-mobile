package app.yandemobile.client.feature.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.yandemobile.client.YandeApplication
import app.yandemobile.client.core.update.AvailableRelease
import app.yandemobile.client.core.update.UpdateCheck
import app.yandemobile.client.core.update.UpdateDownload
import app.yandemobile.client.core.update.UpdateManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/** What the update sheet should be showing. */
sealed interface UpdateUiPhase {
    /** Idle: nothing checked yet, the sheet is closed. */
    data object Idle : UpdateUiPhase

    /** Round trip to the release feed in flight. */
    data object Checking : UpdateUiPhase

    /** Already on the newest release. */
    data object UpToDate : UpdateUiPhase

    /** A newer release exists; the user may download it. */
    data class Available(val release: AvailableRelease) : UpdateUiPhase

    /**
     * APK transfer in flight.
     *
     * @param percent 0..100, or -1 when the total size is unknown. See
     *   [UpdateDownload.Running.percent] for why unknown is a real state rather than a
     *   placeholder.
     */
    data class Downloading(
        val release: AvailableRelease,
        val percent: Int,
        val receivedBytes: Long = 0L,
    ) : UpdateUiPhase {
        /** True when [percent] is a real fraction rather than an unknown. */
        val isDeterminate: Boolean get() = percent >= 0
    }

    /** APK written and ready; the user may hand it to the package installer. */
    data class Ready(val release: AvailableRelease, val file: File) : UpdateUiPhase

    /** Anything that went wrong, already phrased for the user. */
    data class Failed(val message: String) : UpdateUiPhase
}

data class UpdateUiState(
    val phase: UpdateUiPhase = UpdateUiPhase.Idle,
    /** Set when the user must grant "install unknown apps" before an install can run. */
    val requiresInstallPermission: Boolean = false,
) {
    val isBusy: Boolean
        get() = phase is UpdateUiPhase.Checking || phase is UpdateUiPhase.Downloading
}

/**
 * Drives the in-app updater.
 *
 * [UpdateManager] already owns the download progress [StateFlow]; this class mirrors it into
 * a single phase so the sheet never has to reconcile two sources that can disagree (for
 * example, "available" while a download is already half done).
 */
class UpdateViewModel(
    private val manager: UpdateManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(UpdateUiState())
    val uiState: StateFlow<UpdateUiState> = _uiState.asStateFlow()

    /** The release the sheet is currently talking about, kept across phase changes. */
    private var current: AvailableRelease? = null

    /**
     * Checks for a newer build.
     *
     * Silently no-ops while another check or download is running, so a double tap on the
     * settings row cannot start two transfers.
     */
    fun check() {
        if (_uiState.value.isBusy) return

        viewModelScope.launch {
            _uiState.value = UpdateUiState(phase = UpdateUiPhase.Checking)

            val result = try {
                manager.check()
            } catch (cancelled: CancellationException) {
                // The ViewModel was cleared. Leave the phase alone: writing to _uiState from a
                // dead scope is pointless, and the new ViewModel starts from Idle anyway.
                throw cancelled
            }

            when (result) {
                is UpdateCheck.Available -> {
                    current = result.release
                    _uiState.value = UpdateUiState(
                        phase = UpdateUiPhase.Available(result.release),
                    )
                }

                UpdateCheck.UpToDate -> {
                    current = null
                    _uiState.value = UpdateUiState(phase = UpdateUiPhase.UpToDate)
                }

                is UpdateCheck.Failure -> {
                    current = null
                    _uiState.value = UpdateUiState(phase = UpdateUiPhase.Failed(result.message))
                }
            }
        }
    }

    /** Downloads the APK for the release currently on screen. */
    fun download() {
        val release = current ?: return
        if (_uiState.value.isBusy) return

        viewModelScope.launch {
            _uiState.value = UpdateUiState(phase = UpdateUiPhase.Downloading(release, 0))

            // Reached only after `manager.downloadApk` has caught and translated every
            // failure, so the only way out without a value is cancellation - which is
            // rethrown. Falling back to Available keeps the sheet (and the user's retry)
            // usable instead of freezing on the progress bar forever.
            val result = try {
                manager.downloadApk(release)
            } catch (cancelled: CancellationException) {
                throw cancelled
            }

            when (result) {
                is UpdateDownload.Running ->
                    _uiState.value = UpdateUiState(
                        phase = UpdateUiPhase.Downloading(
                            release = release,
                            percent = result.percent,
                            receivedBytes = result.receivedBytes,
                        ),
                    )

                is UpdateDownload.Ready ->
                    _uiState.value = UpdateUiState(
                        phase = UpdateUiPhase.Ready(release, result.file),
                    )

                is UpdateDownload.Failed ->
                    _uiState.value = UpdateUiState(
                        phase = UpdateUiPhase.Failed(result.message),
                    )

                UpdateDownload.Idle ->
                    _uiState.value = UpdateUiState(phase = UpdateUiPhase.Available(release))
            }
        }
    }

    /**
     * Hands the downloaded APK to the system installer.
     *
     * When the "install unknown apps" grant is missing the sheet cannot proceed, so the
     * flag is raised and the UI offers the settings shortcut instead of a button that would
     * silently do nothing.
     */
    fun install() {
        val phase = _uiState.value.phase as? UpdateUiPhase.Ready ?: return

        viewModelScope.launch {
            val failure = manager.install(phase.file)
            if (failure == null) {
                _uiState.update { it.copy(requiresInstallPermission = false) }
                return@launch
            }

            // A missing install grant is the next step, not an error, so the Ready phase
            // (and its button) is kept and only the flag flips. Every other refusal -
            // including a failed database snapshot - ends the attempt, because retrying
            // the button would hit the same wall.
            val needsPermission = !manager.canRequestInstall()
            _uiState.update {
                it.copy(
                    requiresInstallPermission = needsPermission,
                    phase = if (needsPermission) it.phase else UpdateUiPhase.Failed(failure),
                )
            }
        }
    }

    fun openInstallPermissionSettings() {
        manager.openInstallPermissionSettings()
    }

    /** Dismisses the sheet and returns to idle, discarding any finished download state. */
    fun dismiss() {
        current = null
        // Cancels a transfer that may still be running. Without this the coroutine would keep
        // writing to `cacheDir` after the ViewModel reports Idle, and the next check would be
        // refused by [isBusy] until it finished on its own.
        manager.cancelDownload()
        _uiState.value = UpdateUiState()
    }

    companion object {
        fun factory(): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY]
                    as YandeApplication
                UpdateViewModel(manager = app.container.updateManager)
            }
        }
    }
}
