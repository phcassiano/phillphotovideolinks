package com.phill.sonytether.booth

import android.content.Context
import android.content.SharedPreferences

/**
 * Cabine de Fotos: o convidado faz sozinho 4 fotos com a câmera do aparelho, monta a tirinha e
 * leva impressa, pelo QR ou em versão story. Aqui ficam as partes sem tela: temas, estilo da
 * tirinha, ajustes do fotógrafo e a regra da cobrança.
 */
class BoothTheme(
    val id: String,
    val name: String,
    /** Texto padrão da tirinha; "{evento}" e "{data}" são trocados na hora. */
    val text: String,
    val poses: List<String>,
    /** Fundo do papel "cor do tema", tinta do texto e destaque. */
    val paper: Int,
    val ink: Int,
    val accent: Int,
) {
    companion object {
        val ALL = listOf(
            BoothTheme(
                "ano-novo", "Ano Novo", "Feliz Ano Novo",
                listOf("Todo mundo brindando", "Contagem regressiva: cara de surpresa", "Mandando beijo", "Pulando as sete ondas"),
                0xFF0F1B33.toInt(), 0xFFF5D48A.toInt(), 0xFFE9B45A.toInt(),
            ),
            BoothTheme(
                "casamento", "Casamento", "{evento} · {data}",
                listOf("Todo mundo faz um coração", "Olhando para os noivos", "Mandando beijo", "A pose mais elegante"),
                0xFFF6EFE6.toInt(), 0xFF6B4E3D.toInt(), 0xFFC9A27E.toInt(),
            ),
            BoothTheme(
                "aniversario", "Aniversário", "Parabéns! {data}",
                listOf("Cara de quem vai soprar a vela", "Todo mundo sorrindo", "Pose de capa de revista", "Abraço coletivo"),
                0xFFFF5A7A.toInt(), 0xFFFFFFFF.toInt(), 0xFFFFD166.toInt(),
            ),
            BoothTheme(
                "formatura", "Formatura", "Formatura {data}",
                listOf("Jogando o capelo", "Pose de diploma", "Cara de aprovado", "Todo mundo apontando para a câmera"),
                0xFF1B1B1B.toInt(), 0xFFE9B45A.toInt(), 0xFFE9B45A.toInt(),
            ),
            BoothTheme(
                "corporativo", "Corporativo", "{evento}",
                listOf("Sorriso de crachá", "Pose de equipe campeã", "Braços cruzados, cara de chefe", "Todo mundo fazendo joinha"),
                0xFF14324A.toInt(), 0xFFFFFFFF.toInt(), 0xFF4CC3D9.toInt(),
            ),
            BoothTheme(
                "livre", "Livre", "{evento}",
                listOf("Todo mundo faz um coração", "Pose de capa de revista", "Mão na bochecha", "Mandando beijo"),
                0xFF242424.toInt(), 0xFFFFFFFF.toInt(), 0xFFE9B45A.toInt(),
            ),
        )

        fun byId(id: String?) = ALL.firstOrNull { it.id == id } ?: ALL.last()

        /** Troca {evento} e {data} no texto da tirinha. */
        fun fill(text: String, event: String, date: String) =
            text.replace("{evento}", event).replace("{data}", date).replace(Regex("\\s*·\\s*$"), "").replace(Regex("^\\s*·\\s*"), "").trim()
    }
}

/** Papel da tirinha (o fundo em volta das fotos). */
enum class Paper(val label: String) { WHITE("Clássica branca"), BLACK("Preta"), THEME("Cor do tema") }

/** Efeito de cor das 4 fotos. */
enum class Effect(val label: String) { COLOR("Cor"), PB("Preto e branco"), RETRO("Retrô"), WARM("Quente"), COLD("Frio") }

/** Carimbo no pé da tirinha. */
enum class Stamp(val label: String) { NONE("Sem carimbo"), YEAR("Ano"), DATE("Data"), LOGO("Logo") }

/** Onde entra o logo do evento. */
enum class LogoPlace(val label: String) {
    FOOT("No pé, no lugar do texto"),
    ABOVE("No pé, acima do texto"),
    CORNER("Selo no canto de cada foto"),
}

/** Letra do texto da tirinha. */
enum class Font(val label: String) { CLASSIC("Clássica"), SCRIPT("Escrita à mão"), MODERN("Moderna") }

/** Como a tirinha sai na impressora. */
enum class StripPrint(val label: String) {
    /** Duas tirinhas iguais lado a lado no papel 10×15 (corta no meio, como nas cabines de festa). */
    DOUBLE("Duas tirinhas no 10×15 (corta no meio)"),

    /** Uma tirinha 5×15 cm, para impressora com papel de tirinha. */
    STRIP("Uma tirinha 5×15 cm"),
}

/**
 * O formato que sai: a tirinha clássica (4 fotos deitadas numa faixa 1:3) ou uma foto 10×15 cm
 * em pé, com 4 fotos em grade ou 1 foto grande. [aspect] é largura/altura de cada foto;
 * [pageRatio] é altura/largura do papel.
 */
enum class BoothLayout(val label: String, val shots: Int, val aspect: Float, val pageRatio: Float, val noun: String, val male: Boolean = false) {
    STRIP("Tirinha (4 fotos)", 4, 4f / 3f, 3f, "tirinha"),
    STRIP3("Tirinha (3 fotos)", 3, 4f / 3f, 3f, "tirinha"),
    GRID("10×15 com 4 fotos", 4, 3f / 4f, 1.5f, "foto"),
    SINGLE("10×15 com 1 foto", 1, 3f / 4f, 1.5f, "foto"),

    /** Rajada curta que vai e volta sem parar. */
    BOOMERANG("Boomerang", 1, 1f, 1.2f, "boomerang", male = true),

    /** As fotos se alternando, em GIF. */
    GIF("GIF com 4 fotos", 4, 1f, 1.2f, "GIF", male = true),
    ;

    val isPostcard get() = this == GRID || this == SINGLE
    val isGif get() = this == BOOMERANG || this == GIF
    val isStrip get() = this == STRIP || this == STRIP3

    /** "a" / "o", "a sua" / "o seu", "pronta" / "pronto", "da" / "do": para os textos da tela. */
    val art get() = if (male) "o" else "a"
    val mine get() = if (male) "o seu" else "a sua"
    val ready get() = if (male) "pronto" else "pronta"
    val of get() = if (male) "do" else "da"
}

/** O que o convidado escolheu na personalização. */
data class StripStyle(
    val paper: Paper = Paper.WHITE,
    val effect: Effect = Effect.COLOR,
    val text: String = "",
    val stamp: Stamp = Stamp.NONE,
    val font: Font = Font.CLASSIC,
    /** Grão de filme por cima das fotos. */
    val grain: Boolean = false,
    /** Luz quente vazando no canto de cada foto, como filme antigo. */
    val light: Boolean = false,
    /** -50..50. */
    val brightness: Int = 0,
)

enum class PayMode(val label: String) {
    FREE("Grátis (brinde)"),
    PAID("Pago por sessão (Pix ou dinheiro, você confirma)"),
    CODE("Liberado por código"),
}

/** Ajustes da cabine, feitos pelo fotógrafo (segure o nome do evento na tela inicial). */
class BoothSettings(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("booth", Context.MODE_PRIVATE)

    var event: String
        get() = prefs.getString("event", "") ?: ""
        set(v) = prefs.edit().putString("event", v.trim()).apply()

    var themeId: String
        get() = prefs.getString("theme", "livre") ?: "livre"
        set(v) = prefs.edit().putString("theme", v).apply()

    val theme get() = BoothTheme.byId(themeId)

    /** O convidado pode trocar o tema na tela inicial. */
    var guestPicksTheme: Boolean
        get() = prefs.getBoolean("guestTheme", true)
        set(v) = prefs.edit().putBoolean("guestTheme", v).apply()

    var posesOn: Boolean
        get() = prefs.getBoolean("poses", true)
        set(v) = prefs.edit().putBoolean("poses", v).apply()

    /** Poses do tema, uma por linha (vazio = as do tema). */
    fun poses(theme: BoothTheme): List<String> =
        prefs.getString("poses.${theme.id}", null)?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() } ?: theme.poses

    fun setPoses(theme: BoothTheme, text: String) {
        val clean = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        prefs.edit().apply { if (clean.isEmpty() || clean == theme.poses) remove("poses.${theme.id}") else putString("poses.${theme.id}", clean.joinToString("\n")) }.apply()
    }

    /** Texto padrão da tirinha do tema (vazio = o do tema). */
    fun text(theme: BoothTheme): String = prefs.getString("text.${theme.id}", null)?.takeIf { it.isNotBlank() } ?: theme.text

    fun setText(theme: BoothTheme, text: String) {
        prefs.edit().apply { if (text.isBlank() || text.trim() == theme.text) remove("text.${theme.id}") else putString("text.${theme.id}", text.trim()) }.apply()
    }

    /** Cabine online: a peça sobe para o site e o QR leva à página com cadastro (lead). */
    var onlineOn: Boolean
        get() = prefs.getBoolean("onlineOn", false)
        set(v) = prefs.edit().putBoolean("onlineOn", v).apply()

    var onlineKey: String
        get() = prefs.getString("onlineKey", "") ?: ""
        set(v) = prefs.edit().putString("onlineKey", v.trim().uppercase()).apply()

    var onlineUrl: String
        get() = prefs.getString("onlineUrl", null)?.takeIf { it.isNotBlank() } ?: BoothOnline.DEFAULT_URL
        set(v) = prefs.edit().putString("onlineUrl", v.trim().trimEnd('/')).apply()

    var logoPlace: LogoPlace
        get() = runCatching { LogoPlace.valueOf(prefs.getString("logoPlace", LogoPlace.ABOVE.name)!!) }.getOrDefault(LogoPlace.ABOVE)
        set(v) = prefs.edit().putString("logoPlace", v.name).apply()

    /** O convidado escolhe na tela inicial entre tirinha e 10×15 (e quantas fotos). */
    var guestPicksLayout: Boolean
        get() = prefs.getBoolean("guestPicksLayout", true)
        set(v) = prefs.edit().putBoolean("guestPicksLayout", v).apply()

    var countdown: Int
        get() = prefs.getInt("countdown", 3)
        set(v) = prefs.edit().putInt("countdown", v.coerceIn(1, 10)).apply()

    var screenFlash: Boolean
        get() = prefs.getBoolean("flash", true)
        set(v) = prefs.edit().putBoolean("flash", v).apply()

    var sound: Boolean
        get() = prefs.getBoolean("sound", true)
        set(v) = prefs.edit().putBoolean("sound", v).apply()

    /** Câmera da frente (padrão) ou de trás (aparelho virado para o grupo com a tela para o fotógrafo). */
    var frontCamera: Boolean
        get() = prefs.getBoolean("front", true)
        set(v) = prefs.edit().putBoolean("front", v).apply()

    var payMode: PayMode
        get() = runCatching { PayMode.valueOf(prefs.getString("pay", PayMode.FREE.name)!!) }.getOrDefault(PayMode.FREE)
        set(v) = prefs.edit().putString("pay", v.name).apply()

    var priceCents: Long
        get() = prefs.getLong("price", 2000)
        set(v) = prefs.edit().putLong("price", v.coerceAtLeast(0)).apply()

    /** Códigos que liberam uma sessão cada, um por linha. */
    var codes: String
        get() = prefs.getString("codes", "") ?: ""
        set(v) = prefs.edit().putString("codes", v).apply()

    private var usedCodes: Set<String>
        get() = prefs.getStringSet("usedCodes", emptySet()) ?: emptySet()
        set(v) = prefs.edit().putStringSet("usedCodes", v).apply()

    /** Gasta um código; devolve o motivo da recusa, ou null se liberou. */
    fun useCode(typed: String): String? {
        val list = Payment.parseCodes(codes)
        return when (val r = Payment.check(typed, list, usedCodes)) {
            null -> {
                usedCodes = usedCodes + Payment.normalize(typed)
                null
            }
            else -> r
        }
    }

    fun resetCodes() { usedCodes = emptySet() }

    val codesLeft get() = Payment.parseCodes(codes).count { it !in usedCodes }

    /** Senha do fotógrafo para ajustes, confirmar pagamento e sair do modo quiosque (vazio = sem senha). */
    var pin: String
        get() = prefs.getString("pin", "") ?: ""
        set(v) = prefs.edit().putString("pin", v.trim()).apply()

    var autoPrint: Boolean
        get() = prefs.getBoolean("autoPrint", false)
        set(v) = prefs.edit().putBoolean("autoPrint", v).apply()

    var copies: Int
        get() = prefs.getInt("copies", 1)
        set(v) = prefs.edit().putInt("copies", v.coerceIn(1, 5)).apply()

    var layout: BoothLayout
        get() = runCatching { BoothLayout.valueOf(prefs.getString("layout", BoothLayout.STRIP.name)!!) }.getOrDefault(BoothLayout.STRIP)
        set(v) = prefs.edit().putString("layout", v.name).apply()

    var stripPrint: StripPrint
        get() = runCatching { StripPrint.valueOf(prefs.getString("stripPrint", StripPrint.DOUBLE.name)!!) }.getOrDefault(StripPrint.DOUBLE)
        set(v) = prefs.edit().putString("stripPrint", v.name).apply()

    /** Segundos na tela de entrega antes de voltar sozinho para o início. */
    var returnSeconds: Int
        get() = prefs.getInt("return", 45)
        set(v) = prefs.edit().putInt("return", v.coerceIn(10, 300)).apply()

    var kiosk: Boolean
        get() = prefs.getBoolean("kiosk", false)
        set(v) = prefs.edit().putBoolean("kiosk", v).apply()

    /** Sessão da galeria do Revela onde as tirinhas deste evento entram (id da ShootSession). */
    var sessionId: String?
        get() = prefs.getString("session", null)
        set(v) = prefs.edit().putString("session", v).apply()

    var sessionEvent: String?
        get() = prefs.getString("sessionEvent", null)
        set(v) = prefs.edit().putString("sessionEvent", v).apply()

    /** Quantas sessões foram feitas (e quantas pagas) desde que a contagem foi zerada. */
    var sessions: Int
        get() = prefs.getInt("count", 0)
        set(v) = prefs.edit().putInt("count", v).apply()

    var paidSessions: Int
        get() = prefs.getInt("paidCount", 0)
        set(v) = prefs.edit().putInt("paidCount", v).apply()
}

/** A regra da cobrança, sem tela (testada em BoothTest). */
object Payment {
    fun normalize(code: String) = code.trim().uppercase().replace(Regex("\\s+"), "")

    fun parseCodes(text: String) = text.split('\n', ',', ';').map(::normalize).filter { it.isNotEmpty() }.distinct()

    /** null = liberou; senão o aviso para o convidado. */
    fun check(typed: String, codes: List<String>, used: Set<String>): String? {
        val c = normalize(typed)
        return when {
            c.isEmpty() -> "Digite o código."
            c !in codes -> "Código não encontrado. Confira com o fotógrafo."
            c in used -> "Esse código já foi usado."
            else -> null
        }
    }

    /** Precisa passar pela tela de pagamento antes das fotos? Grátis nunca para. */
    fun needsGate(mode: PayMode) = mode != PayMode.FREE

    /** Pode imprimir ou entregar? Só com a sessão liberada (grátis já nasce liberada). */
    fun canDeliver(mode: PayMode, unlocked: Boolean) = mode == PayMode.FREE || unlocked
}


/**
 * Arte do evento guardada no aparelho: o logo do evento (PNG) e uma moldura PNG por formato,
 * desenhada por cima da peça pronta (as áreas das fotos ficam transparentes na arte).
 */
class BoothArt(private val dir: java.io.File) {
    constructor(context: android.content.Context) : this(context.filesDir)

    private val logoFile get() = java.io.File(dir, "booth-event-logo.png")
    private fun frameFile(layout: BoothLayout) = java.io.File(dir, "booth-frame-${layout.name.lowercase()}.png")

    val hasLogo get() = logoFile.exists()
    fun hasFrame(layout: BoothLayout) = frameFile(layout).exists()
    val framed get() = BoothLayout.values().filter { hasFrame(it) }

    /** Guarda o logo; false se não for uma imagem. */
    fun setLogo(bytes: ByteArray): Boolean = valid(bytes) && runCatching { logoFile.writeBytes(bytes) }.isSuccess

    fun clearLogo() {
        logoFile.delete()
    }

    fun setFrame(layout: BoothLayout, bytes: ByteArray): Boolean = valid(bytes) && runCatching { frameFile(layout).writeBytes(bytes) }.isSuccess

    fun clearFrame(layout: BoothLayout) {
        frameFile(layout).delete()
    }

    fun logo(): android.graphics.Bitmap? = decode(logoFile, 1200)
    fun frame(layout: BoothLayout): android.graphics.Bitmap? = decode(frameFile(layout), 2700)

    private fun valid(bytes: ByteArray): Boolean {
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        return o.outWidth > 0 && o.outHeight > 0
    }

    private fun decode(f: java.io.File, maxPx: Int): android.graphics.Bitmap? {
        if (!f.exists()) return null
        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(f.path, o)
        var sample = 1
        while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxPx) sample *= 2
        return android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
    }
}


/**
 * Envio da peça pronta para o site da Cabine online (cabinedophill.phillcassiano.com): o corpo é a
 * prévia (JPEG pequeno) seguida do arquivo final (JPEG ou GIF). Devolve o link da página da foto,
 * que vai no QR, ou null (sem internet, chave errada…) para a cabine usar o QR local.
 */
object BoothOnline {
    const val DEFAULT_URL = "https://cabinedophill.phillcassiano.com"

    fun upload(base: String, key: String, preview: ByteArray, final: ByteArray, gif: Boolean, event: String, instagram: String, studio: String, timeoutMs: Int = 25000): String? = runCatching {
        fun q(v: String) = java.net.URLEncoder.encode(v, "UTF-8")
        val url = java.net.URL("${base.trimEnd('/')}/api/upload?evento=${q(event)}&instagram=${q(instagram.removePrefix("@"))}&estudio=${q(studio)}")
        val c = url.openConnection() as java.net.HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.setFixedLengthStreamingMode(preview.size + final.size)
            c.setRequestProperty("Content-Type", "application/octet-stream")
            c.setRequestProperty("X-Cabine-Chave", key)
            c.setRequestProperty("X-Previa-Tamanho", preview.size.toString())
            c.setRequestProperty("X-Tipo", if (gif) "image/gif" else "image/jpeg")
            c.outputStream.use {
                it.write(preview)
                it.write(final)
            }
            if (c.responseCode != 200) return null
            val body = c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            Regex("\"url\"\\s*:\\s*\"(https?://[^\"]+)\"").find(body)?.groupValues?.get(1)
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    /** Prévia: no máximo [max] px no lado maior, JPEG leve. */
    fun preview(b: android.graphics.Bitmap, max: Int = 900): ByteArray {
        val k = minOf(1f, max.toFloat() / maxOf(b.width, b.height))
        val s = if (k < 1f) android.graphics.Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true) else b
        return java.io.ByteArrayOutputStream().also { s.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    }
}
