package com.phill.sonytether

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Upload em tempo real: cada foto nova sai pronta (preset, edição, recorte, sem marca d'água,
 * JPEG de 3000 px e nome único) numa pasta fixa por plataforma, que o app de envio da
 * plataforma vigia e sobe sozinho. A Fotop e a Banlek não têm envio aberto para outros apps:
 * o caminho delas é a pasta monitorada.
 */
enum class LiveTarget(val id: String, val title: String, val packageName: String?, val site: String, val appName: String) {
    FOTOP("fotop", "Fotop", "com.fotop.fotografos", "https://fotop.com/photographers", "app da Fotop"),
    BANLEK("banlek", "Banlek", BanlekProbe.PACKAGE, "https://banlek.com", "app da Banlek"),

    /** Google Drive pelo DriveSync (Autosync, da MetaCtrl), que vigia a pasta e sobe para o Drive. */
    DRIVE("drive", "Google Drive", "com.ttxapps.drivesync", "https://play.google.com/store/apps/details?id=com.ttxapps.drivesync", "DriveSync");

    /** Imagens/Revela/<pasta>: a mesma em todos os eventos, para configurar o app de envio uma vez só. */
    val folder get() = if (this == DRIVE) DRIVE_FOLDER else "$title ao vivo"
    val path get() = if (folder.startsWith("/")) folder.trim('/').replace("/", " › ") else "Imagens › ${PhotoStore.FOLDER} › $folder"

    /**
     * No Drive, uma pasta só por evento, com o nome dele (o da moldura/impressão); trocou o evento,
     * as fotos novas vão para a pasta nova. Sem nome, a pasta do dia. Nas outras, tudo na pasta fixa.
     */
    fun folderFor(event: String, now: Long = System.currentTimeMillis()) =
        if (this == DRIVE) "$folder/${eventFolder(event, now)}" else folder

    /** O Autosync não vê o tamanho da plataforma: no Drive dá para mandar em alta resolução. */
    val canSendLarge get() = this == DRIVE

    /** O app da plataforma no tablet, se estiver instalado (pelo pacote ou pelo nome na tela inicial). */
    fun launchIntent(context: Context): Intent? {
        val pm = context.packageManager
        packageName?.let { pm.getLaunchIntentForPackage(it)?.let { intent -> return intent } }
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val app = runCatching { pm.queryIntentActivities(home, 0) }.getOrDefault(emptyList()).firstOrNull {
            it.activityInfo.packageName.contains(id, ignoreCase = true) ||
                it.loadLabel(pm).toString().contains(title, ignoreCase = true)
        } ?: return null
        return pm.getLaunchIntentForPackage(app.activityInfo.packageName)
    }

    /** Sem o app: a página dele na Play Store (ou a busca), e o site se não houver Play Store. */
    fun storeIntent(): Intent = Intent(
        Intent.ACTION_VIEW,
        Uri.parse(packageName?.let { "market://details?id=$it" } ?: "market://search?q=${title}%20fotografos"),
    )

    companion object {
        /** A pasta que o DriveSync (Autosync) vigia: DCIM/revela/drive na memória interna, ligada a /revela no Drive. */
        const val DRIVE_FOLDER = "/DCIM/revela/drive"

        /** "Benza no P10" fica "Benza no P10" (sem barras nem caracteres que o Drive ou o Android recusam); vazio, "2026-12-17". */
        fun eventFolder(event: String, now: Long = System.currentTimeMillis()): String =
            event.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+"), " ").replace(Regex("\\s+"), " ").trim().trim('.').take(80)
                .ifEmpty { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(now)) }
    }

    fun siteIntent(): Intent = Intent(Intent.ACTION_VIEW, Uri.parse(site))
}

/** Uma cópia pronta para a plataforma: o arquivo, o visual com que foi feita e de qual "rodada" da pasta. */
class LiveCopy(val uri: Uri, val with: String, val round: Int)

/** Ajustes de cada plataforma. Ficam no aparelho; os da Fotop mantêm as chaves antigas. */
class LiveSettings(private val context: Context, val target: LiveTarget) {
    private val prefs = context.getSharedPreferences("sony-tether", Context.MODE_PRIVATE)
    private val key = target.id

    /** O app de envio está no tablet? (No Drive, com o DriveSync instalado, já começa ligado.) */
    private val appInstalled by lazy { target.packageName?.let { context.packageManager.getLaunchIntentForPackage(it) } != null }

    /**
     * Cada foto nova (ou marcada) entra sozinha na pasta. O Drive começa ligado quando o DriveSync
     * está instalado: tudo o que a câmera fizer com o Revela conectado vai para o Drive.
     */
    var auto: Boolean
        get() = prefs.getBoolean("$key.auto", target == LiveTarget.DRIVE && appInstalled)
        set(value) = prefs.edit().putBoolean("$key.auto", value).apply()

    /** 0 = todas (menos escondidas), 1 = favoritas ♥, 2 = 3 estrelas ou mais. */
    var mode: Int
        get() = prefs.getInt("$key.mode", 0)
        set(value) = prefs.edit().putInt("$key.mode", value.coerceIn(0, 2)).apply()

    /** Não manda as que a seleção automática separou (tremidas, olhos fechados, repetidas). */
    var skipRejected: Boolean
        get() = prefs.getBoolean("$key.skipRejected", target != LiveTarget.DRIVE)
        set(value) = prefs.edit().putBoolean("$key.skipRejected", value).apply()

    /** Só no Drive (e já ligado nele): alta resolução (até 4096 px) em vez dos 3000 px das plataformas. */
    var large: Boolean
        get() = prefs.getBoolean("$key.large", target == LiveTarget.DRIVE)
        set(value) = prefs.edit().putBoolean("$key.large", value).apply()

    /** Sobe quando a pasta é esvaziada para o próximo evento: cópias de rodadas antigas não valem mais. */
    var round: Int
        get() = prefs.getInt("$key.round", 0)
        set(value) = prefs.edit().putInt("$key.round", value).apply()

    fun wants(photo: SessionPhoto) = !photo.hidden && !(skipRejected && photo.rejected) && when (mode) {
        1 -> photo.favorite
        2 -> photo.rating >= 3
        else -> true
    }

    /** A cópia desta foto que ainda está na pasta (da rodada atual). */
    fun copy(photo: SessionPhoto): LiveCopy? = photo.uploads[key]?.takeIf { it.round == round }

    companion object {
        val MODES = arrayOf("Todas as fotos (menos as escondidas)", "Só as favoritas ♥", "Só as de 3 estrelas ou mais")
    }
}
