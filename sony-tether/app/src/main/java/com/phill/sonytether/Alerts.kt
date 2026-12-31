package com.phill.sonytether

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import java.util.Locale

/**
 * Avisos do evento: o que pode dar errado sem você perceber (tablet enchendo, bateria acabando,
 * upload parado por falta de internet). As regras são funções puras, para testar sem aparelho.
 */
object Alerts {
    /** Um aviso: [key] identifica o tipo (para avisar só quando ele aparece), [short] vai na faixa, [detail] no toque. */
    class Alert(val key: String, val short: String, val detail: String)

    const val STORAGE_WARN_BYTES = 2L * 1024 * 1024 * 1024
    const val STORAGE_CRITICAL_BYTES = 500L * 1024 * 1024
    const val BATTERY_WARN = 20

    /** Tamanho médio de uma foto quando a sessão ainda não tem nenhuma (JPEG grande ou RAW). */
    const val DEFAULT_PHOTO_BYTES = 25L * 1024 * 1024

    fun storage(free: Long, photoBytes: Long): Alert? {
        if (free >= STORAGE_WARN_BYTES) return null
        val photos = free / photoBytes.coerceAtLeast(1)
        val gb = String.format(Locale.US, "%.1f", free / 1024.0 / 1024 / 1024).replace('.', ',')
        val critical = free < STORAGE_CRITICAL_BYTES
        return Alert(
            if (critical) "storage-critical" else "storage",
            if (critical) "Tablet quase cheio" else "Pouco espaço no tablet",
            "Sobram $gb GB, cerca de $photos fotos. Apague sessões antigas (depois de copiar para o computador) " +
                "ou esvazie as pastas \"ao vivo\" que a plataforma já subiu.",
        )
    }

    fun cameraBattery(level: Int?): Alert? =
        if (level == null || level > BATTERY_WARN) null
        else Alert("camera-battery", "Bateria da câmera: $level%", "Troque a bateria da câmera no próximo intervalo.")

    fun tabletBattery(level: Int?, charging: Boolean): Alert? =
        if (level == null || charging || level > BATTERY_WARN) null
        else Alert("tablet-battery", "Bateria do tablet: $level%", "Ligue o tablet no carregador: com a tela sempre acesa, ele gasta rápido.")

    fun internet(online: Boolean, uploading: List<String>): Alert? =
        if (online || uploading.isEmpty()) null
        else Alert(
            "internet",
            "Sem internet para o upload",
            "O upload na hora (${uploading.joinToString(" e ")}) está ligado, mas o tablet está sem internet. " +
                "As fotos continuam entrando na pasta e o app da plataforma sobe quando a conexão voltar.",
        )

    // ---- Leituras do aparelho ----

    fun freeBytes(): Long = runCatching { StatFs(Environment.getExternalStorageDirectory().path).availableBytes }.getOrDefault(Long.MAX_VALUE)

    /** Nível (0–100) e se está carregando; null se o sistema não informar. */
    fun tabletBattery(context: Context): Pair<Int, Boolean>? {
        val intent = runCatching { context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull() ?: return null
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return null
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        return level * 100 / scale to plugged
    }

    /** Internet de verdade (rede validada), não só Wi-Fi ligado. */
    fun online(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = runCatching { cm.getNetworkCapabilities(cm.activeNetwork) }.getOrNull() ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
