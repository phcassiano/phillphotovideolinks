package com.phill.sonytether

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import java.io.FileOutputStream

/**
 * Impressão pelo sistema do Android (Canon Print Service / Mopria): um documento com uma foto
 * montada por página, no papel cartão-postal da Selphy (100 × 148 mm), sem margens. A foto é
 * girada para ocupar a página quando ela e o papel estão em orientações diferentes.
 */
object PhotoPrinting {
    val SELPHY_POSTCARD: PrintAttributes.MediaSize = PrintAttributes.MediaSize.JPN_HAGAKI

    fun print(context: Context, jobName: String, pages: List<Uri>, media: PrintAttributes.MediaSize = SELPHY_POSTCARD) {
        val manager = context.getSystemService(Context.PRINT_SERVICE) as PrintManager
        val attributes = PrintAttributes.Builder()
            .setMediaSize(media)
            .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .build()
        manager.print(jobName, Adapter(context.applicationContext, jobName, pages), attributes)
    }

    private class Adapter(private val context: Context, private val name: String, private val pages: List<Uri>) : PrintDocumentAdapter() {
        private var attributes: PrintAttributes? = null
        private val main = Handler(Looper.getMainLooper())

        override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal, callback: LayoutResultCallback, extras: Bundle?) {
            if (cancel.isCanceled) return callback.onLayoutCancelled()
            attributes = new
            val info = PrintDocumentInfo.Builder("$name.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_PHOTO)
                .setPageCount(pages.size)
                .build()
            callback.onLayoutFinished(info, old != new)
        }

        override fun onWrite(ranges: Array<out PageRange>, destination: ParcelFileDescriptor, cancel: CancellationSignal, callback: WriteResultCallback) {
            val attrs = attributes ?: return callback.onWriteFailed("Sem tamanho de papel")
            // Ler e desenhar as fotos fora da thread da tela.
            Thread {
                try {
                    val document = PrintedPdfDocument(context, attrs)
                    pages.forEachIndexed { i, uri ->
                        if (cancel.isCanceled) {
                            document.close()
                            main.post { callback.onWriteCancelled() }
                            return@Thread
                        }
                        val page = document.startPage(i)
                        PhotoStore.readBytes(context, uri)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.let { bitmap ->
                            val c = page.canvas
                            c.drawBitmap(bitmap, fill(bitmap.width, bitmap.height, c.width.toFloat(), c.height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                            bitmap.recycle()
                        }
                        document.finishPage(page)
                    }
                    FileOutputStream(destination.fileDescriptor).use { document.writeTo(it) }
                    document.close()
                    main.post { callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES)) }
                } catch (e: Exception) {
                    DiagLog.add("imprimir: ${e.javaClass.simpleName}: ${e.message}")
                    main.post { callback.onWriteFailed(e.message) }
                }
            }.start()
        }
    }

    /**
     * Matriz que põe a imagem ([w]×[h]) ocupando a página inteira, girando 90° se a página for
     * em pé e a imagem deitada (ou o contrário), e cortando o mínimo que sobrar.
     */
    fun fill(w: Int, h: Int, pageW: Float, pageH: Float): Matrix {
        val rotate = (w > h) != (pageW > pageH)
        val iw = if (rotate) h.toFloat() else w.toFloat()
        val ih = if (rotate) w.toFloat() else h.toFloat()
        val scale = maxOf(pageW / iw, pageH / ih)
        return Matrix().apply {
            postTranslate(-w / 2f, -h / 2f)
            if (rotate) postRotate(90f)
            postScale(scale, scale)
            postTranslate(pageW / 2f, pageH / 2f)
        }
    }
}
