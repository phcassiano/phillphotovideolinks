package com.phill.sonytether

import android.app.Activity
import android.content.pm.ActivityInfo

/**
 * Nos modos de mostrar fotos (cliente, exibição, cabine), a tela acompanha a foto: vertical
 * fica em pé, horizontal fica deitada, cada uma ocupando a tela. Foto quase quadrada não gira.
 */
object PhotoOrientation {
    /** Orientação pedida para uma foto [width]×[height]; null se for quase quadrada. */
    fun forSize(width: Int, height: Int): Int? = when {
        width <= 0 || height <= 0 -> null
        height > width * 1.05f -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        width > height * 1.05f -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else -> null
    }

    fun follow(activity: Activity, width: Int, height: Int) {
        val wanted = forSize(width, height) ?: return
        if (activity.requestedOrientation != wanted) activity.requestedOrientation = wanted
    }

    fun release(activity: Activity, fallback: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
        if (activity.requestedOrientation != fallback) activity.requestedOrientation = fallback
    }
}
