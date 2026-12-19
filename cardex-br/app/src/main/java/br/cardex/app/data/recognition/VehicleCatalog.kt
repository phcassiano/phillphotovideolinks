package br.cardex.app.data.recognition

import br.cardex.app.domain.model.GarageCar
import br.cardex.app.domain.model.Rarity
import br.cardex.app.domain.model.Rarity.COMUM
import br.cardex.app.domain.model.Rarity.EPICO
import br.cardex.app.domain.model.Rarity.INCOMUM
import br.cardex.app.domain.model.Rarity.LENDARIO
import br.cardex.app.domain.model.Rarity.RARO

/**
 * Catálogo de referência do "CarDex": modelos colecionáveis com raridade no
 * contexto das ruas brasileiras. Usado pela coleção, pelo provedor simulado e
 * para definir a raridade quando o usuário corrige a identificação manualmente.
 *
 * Valores são faixas ilustrativas de mercado de usados, sem fonte oficial.
 */
data class CatalogEntry(
    val make: String,
    val model: String,
    val generation: String?,
    val yearStart: Int,
    val yearEnd: Int,
    val bodyType: String,
    val category: String,
    val rarity: Rarity,
    val valueMin: Long,
    val valueMax: Long,
    val seats: Int,
    val doors: Int,
) {
    val key: String get() = GarageCar.collectionKey(make, model)
}

object VehicleCatalog {
    val entries: List<CatalogEntry> = listOf(
        // Comuns: as ruas do dia a dia
        CatalogEntry("Volkswagen", "Gol", "G5", 2008, 2016, "Hatch", "Hatch compacto", COMUM, 25_000, 42_000, 5, 4),
        CatalogEntry("Fiat", "Uno", "Mille", 2004, 2013, "Hatch", "Hatch compacto", COMUM, 14_000, 26_000, 5, 4),
        CatalogEntry("Chevrolet", "Onix", "2ª geração", 2020, 2025, "Hatch", "Hatch compacto", COMUM, 65_000, 95_000, 5, 4),
        CatalogEntry("Hyundai", "HB20", "2ª geração", 2020, 2025, "Hatch", "Hatch compacto", COMUM, 62_000, 92_000, 5, 4),
        CatalogEntry("Fiat", "Strada", "2ª geração", 2021, 2025, "Picape", "Picape compacta", COMUM, 85_000, 125_000, 2, 2),
        CatalogEntry("Fiat", "Argo", null, 2018, 2025, "Hatch", "Hatch compacto", COMUM, 55_000, 90_000, 5, 4),
        CatalogEntry("Volkswagen", "Polo", "6ª geração", 2018, 2025, "Hatch", "Hatch compacto", COMUM, 65_000, 110_000, 5, 4),
        CatalogEntry("Renault", "Kwid", null, 2018, 2025, "Hatch", "Subcompacto", COMUM, 40_000, 70_000, 5, 4),
        CatalogEntry("Hyundai", "Creta", "2ª geração", 2022, 2025, "SUV", "SUV compacto", COMUM, 110_000, 160_000, 5, 4),
        CatalogEntry("Nissan", "Kicks", null, 2017, 2025, "SUV", "SUV compacto", COMUM, 80_000, 130_000, 5, 4),
        CatalogEntry("Volkswagen", "T-Cross", null, 2020, 2025, "SUV", "SUV compacto", COMUM, 100_000, 160_000, 5, 4),
        CatalogEntry("Chevrolet", "Tracker", "2ª geração", 2021, 2025, "SUV", "SUV compacto", COMUM, 100_000, 150_000, 5, 4),
        CatalogEntry("Renault", "Duster", null, 2016, 2024, "SUV", "SUV compacto", COMUM, 60_000, 110_000, 5, 4),
        CatalogEntry("Toyota", "Etios", null, 2013, 2021, "Sedã", "Sedã compacto", COMUM, 40_000, 70_000, 5, 4),
        // Incomuns
        CatalogEntry("Toyota", "Corolla", "12ª geração", 2020, 2025, "Sedã", "Sedã médio", INCOMUM, 120_000, 180_000, 5, 4),
        CatalogEntry("Honda", "Civic", "10ª geração", 2017, 2021, "Sedã", "Sedã médio", INCOMUM, 100_000, 150_000, 5, 4),
        CatalogEntry("Jeep", "Compass", null, 2017, 2025, "SUV", "SUV médio", INCOMUM, 110_000, 200_000, 5, 4),
        CatalogEntry("Toyota", "Hilux", "8ª geração", 2016, 2025, "Picape", "Picape média", INCOMUM, 180_000, 320_000, 5, 4),
        CatalogEntry("Fiat", "Toro", null, 2017, 2025, "Picape", "Picape intermediária", INCOMUM, 100_000, 180_000, 5, 4),
        CatalogEntry("Ford", "Ranger", "3ª geração", 2013, 2023, "Picape", "Picape média", INCOMUM, 120_000, 260_000, 5, 4),
        CatalogEntry("Chevrolet", "S10", null, 2013, 2025, "Picape", "Picape média", INCOMUM, 120_000, 260_000, 5, 4),
        CatalogEntry("BYD", "Dolphin", null, 2023, 2025, "Hatch", "Hatch elétrico", INCOMUM, 120_000, 160_000, 5, 4),
        CatalogEntry("Audi", "A3", "Sedan", 2014, 2020, "Sedã", "Sedã premium", INCOMUM, 90_000, 150_000, 5, 4),
        CatalogEntry("Chevrolet", "Chevette", null, 1973, 1993, "Sedã", "Clássico nacional", INCOMUM, 12_000, 35_000, 5, 2),
        // Raros
        CatalogEntry("Volkswagen", "Golf GTI", "MK7", 2014, 2019, "Hatch", "Hatch esportivo", RARO, 145_000, 185_000, 5, 4),
        CatalogEntry("BMW", "320i", "G20", 2019, 2025, "Sedã", "Sedã premium", RARO, 200_000, 320_000, 5, 4),
        CatalogEntry("Mercedes-Benz", "C 200", "W205", 2015, 2021, "Sedã", "Sedã premium", RARO, 150_000, 240_000, 5, 4),
        CatalogEntry("Mini", "Cooper S", "F56", 2015, 2024, "Hatch", "Compacto premium", RARO, 130_000, 230_000, 4, 2),
        CatalogEntry("Tesla", "Model 3", null, 2019, 2025, "Sedã", "Sedã elétrico", RARO, 220_000, 330_000, 5, 4),
        CatalogEntry("Ford", "Maverick", "Híbrida", 2022, 2025, "Picape", "Picape intermediária", RARO, 180_000, 240_000, 5, 4),
        CatalogEntry("Volkswagen", "Fusca", null, 1959, 1996, "Clássico", "Clássico nacional", RARO, 20_000, 70_000, 4, 2),
        CatalogEntry("Volkswagen", "Kombi", null, 1957, 2013, "Utilitário", "Clássico utilitário", RARO, 35_000, 120_000, 9, 3),
        CatalogEntry("Fiat", "147", null, 1976, 1987, "Hatch", "Clássico nacional", RARO, 15_000, 45_000, 5, 2),
        // Épicos
        CatalogEntry("Ford", "Mustang", "GT (6ª geração)", 2018, 2023, "Esportivo", "Cupê esportivo", EPICO, 330_000, 520_000, 4, 2),
        CatalogEntry("Chevrolet", "Camaro", "SS (6ª geração)", 2016, 2023, "Esportivo", "Cupê esportivo", EPICO, 300_000, 480_000, 4, 2),
        CatalogEntry("Porsche", "911 Carrera", "992", 2019, 2025, "Esportivo", "Esportivo premium", EPICO, 750_000, 1_100_000, 4, 2),
        CatalogEntry("Chevrolet", "Opala", null, 1969, 1992, "Clássico", "Clássico nacional", EPICO, 40_000, 150_000, 5, 2),
        CatalogEntry("Toyota", "Bandeirante", null, 1962, 2001, "Utilitário", "Clássico 4x4", EPICO, 60_000, 180_000, 5, 2),
        CatalogEntry("Ford", "Maverick GT", "V8 clássico", 1973, 1979, "Clássico", "Clássico esportivo", EPICO, 80_000, 250_000, 5, 2),
        // Lendários
        CatalogEntry("Puma", "GTE", null, 1970, 1980, "Clássico", "Esportivo nacional", LENDARIO, 120_000, 300_000, 2, 2),
        CatalogEntry("Gurgel", "BR-800", null, 1988, 1991, "Clássico", "Clássico nacional", LENDARIO, 30_000, 90_000, 4, 2),
        CatalogEntry("Ferrari", "296 GTB", null, 2022, 2025, "Esportivo", "Superesportivo", LENDARIO, 3_000_000, 4_200_000, 2, 2),
        CatalogEntry("Lamborghini", "Huracán", null, 2015, 2024, "Esportivo", "Superesportivo", LENDARIO, 2_500_000, 4_000_000, 2, 2),
    )

    private val byKey: Map<String, CatalogEntry> = entries.associateBy { it.key }

    fun find(make: String, model: String): CatalogEntry? = byKey[GarageCar.collectionKey(make, model)]

    val makes: List<String> get() = entries.map { it.make }.distinct().sorted()
}
