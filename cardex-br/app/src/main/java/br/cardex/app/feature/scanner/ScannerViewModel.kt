package br.cardex.app.feature.scanner

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.cardex.app.data.local.prefs.RecognitionMode
import br.cardex.app.data.local.prefs.SettingsRepository
import br.cardex.app.data.privacy.ImagePrivacyProcessor
import br.cardex.app.data.repository.ScanPipeline
import br.cardex.app.data.repository.ScanSessionStore
import br.cardex.app.domain.model.ImageQualityIssue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

sealed interface ScanUiState {
    data object Idle : ScanUiState
    data object Capturing : ScanUiState
    data object Protecting : ScanUiState
    data object Recognizing : ScanUiState
    data class QualityProblem(val issue: ImageQualityIssue) : ScanUiState
    data class Failed(val message: String) : ScanUiState
    /** Resultado pronto em [ScanSessionStore]: navegar para a tela de resultado. */
    data object Done : ScanUiState
}

class ScannerViewModel(
    private val pipeline: ScanPipeline,
    private val sessions: ScanSessionStore,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow<ScanUiState>(ScanUiState.Idle)
    val state: StateFlow<ScanUiState> = _state.asStateFlow()

    val isMockMode: StateFlow<Boolean> = settings.settings
        .map { it.recognitionMode == RecognitionMode.MOCK }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    private var job: Job? = null
    private var pendingCapture: File? = null
    private var pendingQuality: ScanPipeline.Step.Protected? = null

    val isBusy: Boolean get() = _state.value in listOf(ScanUiState.Capturing, ScanUiState.Protecting, ScanUiState.Recognizing)

    fun newCaptureFile(): File = pipeline.newCaptureFile().also {
        pendingCapture = it
        _state.value = ScanUiState.Capturing
    }

    fun onCaptureFailed() {
        pendingCapture?.delete()
        _state.value = ScanUiState.Failed("Não foi possível capturar a foto. Tente novamente.")
    }

    fun onCaptured(file: File) {
        job = viewModelScope.launch {
            try {
                _state.value = ScanUiState.Protecting
                val checkQuality = !settings.current().skipQualityCheck
                when (val step = pipeline.protect(file, checkQuality)) {
                    is ScanPipeline.Step.QualityProblem -> {
                        pendingQuality = step.protectedStep
                        _state.value = ScanUiState.QualityProblem(step.issue)
                    }
                    is ScanPipeline.Step.Protected -> recognize(step)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ImagePrivacyProcessor.PrivacyProcessingException) {
                _state.value = ScanUiState.Failed(
                    "Não conseguimos proteger a imagem (borrar placas e rostos), então ela não foi usada. Tente de novo."
                )
            }
        }
    }

    /** Usuário escolheu analisar mesmo com a imagem escura/tremida. */
    fun continueAnyway() {
        val step = pendingQuality ?: return
        pendingQuality = null
        job = viewModelScope.launch { recognize(step) }
    }

    private suspend fun recognize(step: ScanPipeline.Step.Protected) {
        _state.value = ScanUiState.Recognizing
        try {
            sessions.put(pipeline.recognize(step))
            _state.value = ScanUiState.Done
        } catch (e: CancellationException) {
            step.sanitized.sanitizedFile.delete()
            throw e
        }
    }

    /** Cancela em qualquer etapa e apaga os arquivos temporários. */
    fun cancel() {
        job?.cancel()
        job = null
        pendingCapture?.delete()
        pendingQuality?.sanitized?.sanitizedFile?.delete()
        pendingQuality = null
        _state.value = ScanUiState.Idle
    }

    fun reset() {
        pendingQuality?.sanitized?.sanitizedFile?.delete()
        pendingQuality = null
        _state.value = ScanUiState.Idle
    }

    fun consumeDone() {
        if (_state.value == ScanUiState.Done) _state.value = ScanUiState.Idle
    }

    override fun onCleared() {
        cancel()
    }
}
