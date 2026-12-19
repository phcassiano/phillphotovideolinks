package br.cardex.app.feature.scanresult

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.cardex.app.data.local.prefs.SettingsRepository
import br.cardex.app.data.repository.GarageRepository
import br.cardex.app.data.repository.SaveResult
import br.cardex.app.data.repository.ScanDraft
import br.cardex.app.data.repository.ScanSession
import br.cardex.app.data.repository.ScanSessionStore
import br.cardex.app.domain.model.RecognitionOutcome
import br.cardex.app.domain.model.VehicleAlternative
import br.cardex.app.domain.model.YearRange
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ScanResultState(
    val session: ScanSession? = null,
    val draft: ScanDraft? = null,
    val selectedAlternative: VehicleAlternative? = null,
    val saving: Boolean = false,
    val saved: SaveResult? = null,
    val error: String? = null,
)

class ScanResultViewModel(
    private val sessions: ScanSessionStore,
    private val garage: GarageRepository,
    private val settings: SettingsRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(
        sessions.current.let { s ->
            ScanResultState(session = s, draft = (s?.outcome as? RecognitionOutcome.Success)?.recognition?.let(ScanDraft::from))
        }
    )
    val state: StateFlow<ScanResultState> = _state.asStateFlow()

    fun chooseAlternative(alt: VehicleAlternative?) {
        val recognition = (_state.value.session?.outcome as? RecognitionOutcome.Success)?.recognition ?: return
        val original = ScanDraft.from(recognition)
        _state.update {
            it.copy(
                selectedAlternative = alt,
                draft = if (alt == null) original else original.withAlternative(alt.make, alt.model, alt.confidence),
            )
        }
    }

    fun applyManualCorrection(make: String, model: String, yearStart: Int?, yearEnd: Int?) {
        val draft = _state.value.draft ?: return
        val years = when {
            yearStart != null && yearEnd != null -> YearRange(minOf(yearStart, yearEnd), maxOf(yearStart, yearEnd))
            yearStart != null -> YearRange(yearStart, yearStart)
            yearEnd != null -> YearRange(yearEnd, yearEnd)
            else -> null
        }
        _state.update { it.copy(draft = draft.withManualCorrection(make, model, years), selectedAlternative = null) }
    }

    fun save() {
        val s = _state.value
        val draft = s.draft ?: return
        if (s.saving || s.saved != null) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            runCatching {
                val prefs = settings.current()
                val city = prefs.city.takeIf { prefs.cityConsent && it.isNotBlank() }
                garage.save(draft, s.session?.sanitizedImage, city)
            }.onSuccess { result ->
                sessions.consume()
                _state.update { it.copy(saving = false, saved = result) }
            }.onFailure { e ->
                _state.update { it.copy(saving = false, error = "Não foi possível salvar: ${e.message ?: "erro desconhecido"}") }
            }
        }
    }

    fun discard() {
        if (_state.value.saved == null) sessions.discard()
    }

    override fun onCleared() {
        discard()
    }
}
