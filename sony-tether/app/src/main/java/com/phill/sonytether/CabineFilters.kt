package com.phill.sonytether

/**
 * Filtros prontos da Revela Cabine, para o convidado escolher na hora. São presets no formato
 * do Lightroom, então o mesmo motor de cor do app ([PresetLook]) aplica todos.
 */
object CabineFilters {
    class Filter(val id: String, val name: String, val preset: Preset?)

    private fun preset(name: String, vararg values: Pair<String, Double>) = Preset(name, values.toMap(), emptyMap(), emptyMap(), emptyList())

    val ALL = listOf(
        Filter("original", "Original", null),
        // Preto e branco de revista: contraste e um pouco de claridade.
        Filter(
            "pb", "P&B",
            preset("P&B", "Saturation" to -100.0, "Contrast2012" to 35.0, "Clarity2012" to 15.0, "Blacks2012" to -10.0, "Whites2012" to 10.0),
        ),
        // Sépia: tira a cor e tinge sombras e luzes de marrom dourado.
        Filter(
            "sepia", "Sépia",
            preset(
                "Sépia", "Saturation" to -100.0, "Contrast2012" to 10.0, "Exposure2012" to 0.1,
                "SplitToningShadowHue" to 30.0, "SplitToningShadowSaturation" to 45.0,
                "SplitToningHighlightHue" to 40.0, "SplitToningHighlightSaturation" to 35.0,
            ),
        ),
        // Alta exposição: claro e suave, abre as sombras e segura os realces (bom para pele).
        Filter(
            "luz", "Luz",
            preset("Luz", "Exposure2012" to 1.4, "Highlights2012" to -70.0, "Shadows2012" to 60.0, "Whites2012" to -15.0, "Contrast2012" to -25.0, "Blacks2012" to 25.0, "Vibrance" to 10.0),
        ),
        // Filme: quente, pretos lavados e vinheta leve, com cara de analógico.
        Filter(
            "filme", "Filme",
            preset(
                "Filme", "IncrementalTemperature" to 32.0, "IncrementalTint" to 8.0, "Blacks2012" to 50.0, "Contrast2012" to -12.0,
                "Saturation" to -25.0, "Vibrance" to 10.0, "PostCropVignetteAmount" to -35.0,
            ),
        ),
        // Vibrante: cores fortes e contraste, para festa.
        Filter(
            "vibrante", "Vibrante",
            preset("Vibrante", "Vibrance" to 45.0, "Saturation" to 10.0, "Contrast2012" to 25.0, "Clarity2012" to 20.0, "Dehaze" to 10.0),
        ),
    )

    private val looks = HashMap<String, PresetLook?>()

    /** O visual pronto de um filtro (a tabela de cor é montada uma vez só). */
    @Synchronized
    fun look(filter: Filter): PresetLook? = looks.getOrPut(filter.id) { filter.preset?.let { PresetLook(it, 1f) } }
}
