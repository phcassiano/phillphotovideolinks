package com.phill.sonytether.auto

/**
 * Perfis de partida: montam a linha, o sentido e os limites para cada tipo de prova. Depois de
 * escolher, dá para ajustar tudo na tela.
 */
enum class AutoProfile(val title: String, val hint: String, val settings: AutoSettings, val minShutter: Long) {
    RACE(
        "Corrida (ponto fixo)",
        "Celular de lado para a pista, atletas passando da esquerda para a direita (ou ao contrário). Linha em pé no meio da imagem.",
        AutoSettings(Line(0.5f, 0.05f, 0.5f, 0.95f), Zone(0f, 0.1f, 1f, 1f), Direction.ANY, minHeight = 0.25f, cooldownMs = 600, burst = 3, maxPerMinute = 90),
        1_000_000_000L / 1000,
    ),
    HEAD_ON(
        "Corrida de frente (vindo ou indo)",
        "Celular na beira da pista, olhando ao longo dela. Linha deitada atravessando a pista na parte de baixo: dispara quando os pés do atleta passam por ela, vindo ou indo.",
        AutoSettings(Line(0.02f, 0.72f, 0.98f, 0.72f), Zone.ALL, Direction.ANY, minHeight = 0.3f, cooldownMs = 400, burst = 5, burstIntervalMs = 120, keepPerBurst = 2, maxPerMinute = 300),
        1_000_000_000L / 1000,
    ),
    FINISH(
        "Chegada / pódio",
        "Celular de frente para a chegada. Linha deitada na parte de baixo: dispara quando o atleta chega perto.",
        AutoSettings(Line(0.05f, 0.62f, 0.95f, 0.62f), Zone.ALL, Direction.BACKWARD, minHeight = 0.35f, cooldownMs = 1500, burst = 3, maxPerMinute = 60),
        1_000_000_000L / 640,
    ),
    CROSSFIT(
        "Crossfit",
        "Celular fixo no box do atleta. Linha deitada na altura do peito: dispara quando ele sobe (barra, salto, wall ball).",
        AutoSettings(Line(0.05f, 0.4f, 0.95f, 0.4f), Zone(0.1f, 0f, 0.9f, 1f), Direction.FORWARD, minHeight = 0.3f, cooldownMs = 3000, burst = 2, maxPerMinute = 20, feet = false),
        1_000_000_000L / 500,
    ),
    BEACH_TENNIS(
        "Beach tennis",
        "Celular no fundo da quadra. Linha deitada acima da cabeça: dispara no salto e no smash.",
        AutoSettings(Line(0.05f, 0.35f, 0.95f, 0.35f), Zone(0f, 0f, 1f, 1f), Direction.FORWARD, minHeight = 0.2f, cooldownMs = 2000, burst = 3, maxPerMinute = 30, feet = false),
        1_000_000_000L / 1600,
    ),
}
