package ie.receiptrelief.app.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import ie.receiptrelief.app.data.ReceiptRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/** Result of importing pages: encrypted image files plus the text read from them. */
data class ImportedPages(val imageFiles: List<String>, val text: String)

/**
 * Turns scanned images or a PDF into encrypted JPEGs and reads their text with ML Kit's
 * bundled, fully offline text recognizer.
 */
class Importer(private val context: Context, private val repo: ReceiptRepository) {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun importImages(uris: List<Uri>): ImportedPages {
        val bitmaps = withContext(Dispatchers.IO) { uris.mapNotNull { decode(it) } }
        return importBitmaps(bitmaps)
    }

    suspend fun importPdf(uri: Uri, maxPages: Int = 5): ImportedPages {
        val bitmaps = withContext(Dispatchers.IO) {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { fd -> renderPdf(fd, maxPages) } ?: emptyList()
        }
        return importBitmaps(bitmaps)
    }

    suspend fun importAny(uri: Uri): ImportedPages {
        val type = context.contentResolver.getType(uri) ?: ""
        return if (type == "application/pdf" || uri.toString().endsWith(".pdf", true)) importPdf(uri) else importImages(listOf(uri))
    }

    private suspend fun importBitmaps(bitmaps: List<Bitmap>): ImportedPages {
        val files = mutableListOf<String>()
        val text = StringBuilder()
        for (bmp in bitmaps) {
            val jpeg = withContext(Dispatchers.Default) { ReceiptRepository.toJpeg(bmp) }
            files += repo.storeJpeg(jpeg)
            val read = runCatching { recognizer.process(InputImage.fromBitmap(bmp, 0)).await().text }.getOrDefault("")
            if (read.isNotBlank()) text.appendLine(read)
        }
        return ImportedPages(files, text.toString())
    }

    private fun decode(uri: Uri): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 3000) sample *= 2
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }.getOrNull()

    private fun renderPdf(fd: ParcelFileDescriptor, maxPages: Int): List<Bitmap> {
        val pdf = PdfRenderer(fd)
        try {
            return (0 until minOf(pdf.pageCount, maxPages)).map { i ->
                val page = pdf.openPage(i)
                try {
                    val scale = 2000f / maxOf(page.width, page.height)
                    val bmp = Bitmap.createBitmap((page.width * scale).toInt(), (page.height * scale).toInt(), Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                } finally {
                    page.close()
                }
            }
        } finally {
            pdf.close()
        }
    }
}
