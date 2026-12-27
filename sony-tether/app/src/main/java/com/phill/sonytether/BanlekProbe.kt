package com.phill.sonytether

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

/**
 * Spike da Banlek: o que o app Android da Banlek para fotógrafos (Banlek Tethered Capture) aceita
 * de outros apps, lido só pelo que o Android expõe publicamente (pacote instalado e Intents de
 * compartilhar). Nada de API privada, login, acessibilidade ou tráfego interceptado.
 */
object BanlekProbe {
    const val PACKAGE = "com.banlek.fotografo"

    private fun handlers(context: Context, intent: Intent): List<String> = runCatching {
        context.packageManager.queryIntentActivities(intent.setPackage(PACKAGE), 0).map { it.activityInfo.name.removePrefix(PACKAGE) }
    }.getOrDefault(emptyList())

    /** Linhas para o Diagnóstico: instalado? versão? recebe JPEG pelo "Compartilhar"? (uma e várias) */
    fun report(context: Context): List<String> {
        val pm = context.packageManager
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(PACKAGE, PackageManager.PackageInfoFlags.of(0))
            else @Suppress("DEPRECATION") pm.getPackageInfo(PACKAGE, 0)
        }.getOrNull() ?: return listOf("Banlek: app $PACKAGE não instalado")
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        val one = handlers(context, Intent(Intent.ACTION_SEND).setType("image/jpeg"))
        val many = handlers(context, Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/jpeg"))
        val view = handlers(context, Intent(Intent.ACTION_VIEW, Uri.parse("https://banlek.com/")))
        return listOf(
            "Banlek: $PACKAGE ${info.versionName} ($code) instalado",
            "Banlek: compartilhar 1 JPEG → ${one.ifEmpty { listOf("não aceita") }.joinToString()}",
            "Banlek: compartilhar vários JPEG → ${many.ifEmpty { listOf("não aceita") }.joinToString()}",
            "Banlek: abre links banlek.com → ${view.ifEmpty { listOf("não") }.joinToString()}",
        )
    }

    /** "Compartilhar" de uma foto direto para o app da Banlek, ou null se ele não aceitar. */
    fun share(context: Context, photo: Uri): Intent? {
        val intent = Intent(Intent.ACTION_SEND).setType("image/jpeg").setPackage(PACKAGE)
            .putExtra(Intent.EXTRA_STREAM, photo)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri("foto", photo)
        return intent.takeIf { handlers(context, Intent(Intent.ACTION_SEND).setType("image/jpeg")).isNotEmpty() }
    }
}
