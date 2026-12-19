package br.cardex.app.data.recognition.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Espelha o contrato POST /v1/vehicles/recognize (ver docs/backend-contract.md). */
@Serializable
data class RecognizeResponseDto(
    @SerialName("scan_id") val scanId: String? = null,
    @SerialName("is_vehicle") val isVehicle: Boolean = false,
    /** Extensão opcional do contrato: quantos veículos foram detectados. */
    @SerialName("vehicle_count") val vehicleCount: Int? = null,
    val make: String? = null,
    val model: String? = null,
    val generation: String? = null,
    @SerialName("year_range") val yearRange: YearRangeDto? = null,
    val category: String? = null,
    @SerialName("body_type") val bodyType: String? = null,
    val color: String? = null,
    val confidence: Float = 0f,
    val rarity: String? = null,
    @SerialName("estimated_value_brl") val estimatedValue: EstimatedValueDto? = null,
    val specs: SpecsDto? = null,
    val alternatives: List<AlternativeDto> = emptyList(),
)

@Serializable
data class YearRangeDto(val start: Int? = null, val end: Int? = null)

@Serializable
data class EstimatedValueDto(
    val min: Long? = null,
    val max: Long? = null,
    val currency: String? = null,
    @SerialName("source_label") val sourceLabel: String? = null,
    val disclaimer: String? = null,
)

@Serializable
data class SpecsDto(
    val seats: Int? = null,
    val doors: Int? = null,
    val fuel: String? = null,
    val transmission: String? = null,
    val engine: String? = null,
)

@Serializable
data class AlternativeDto(
    val make: String,
    val model: String,
    val confidence: Float = 0f,
)

/** Corpo de erro opcional: {"error": "multiple_vehicles", "message": "..."} */
@Serializable
data class ErrorDto(val error: String? = null, val message: String? = null)
