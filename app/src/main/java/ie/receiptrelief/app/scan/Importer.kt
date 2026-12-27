package ie.receiptrelief.app.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import ie.receiptrelief.app.data.ReceiptRepository
import ie.receiptrelief.core.OcrLine
import ie.receiptrelief.core.RowBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.hypot

/** Result of importing pages: encrypted image files plus the text read from them. */
data class ImportedPages(val imageFiles: List<String>, val text: String)

/**
 * Turns scanned images or a PDF into encrypted JPEGs and reads their text with ML Kit's
 * bundled, fully offline text recognizer.
 */
class Importer(private val context: Context, private val repo: ReceiptRepository) {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun importImages(uris: List<Uri>): ImportedPages = importPages(uris.size) { decode(uris[it]) }

    suspend fun importPdf(uri: Uri, maxPages: Int = 5): ImportedPages =
        context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
            PdfRenderer(fd).use { pdf -> importPages(minOf(pdf.pageCount, maxPages)) { renderPage(pdf, it) } }
        } ?: ImportedPages(emptyList(), "")

    suspend fun importAny(uri: Uri): ImportedPages {
        val type = context.contentResolver.getType(uri) ?: ""
        return if (type == "application/pdf" || uri.toString().endsWith(".pdf", true)) importPdf(uri) else importImages(listOf(uri))
    }

    /** Loads one page at a time, because pages are kept large enough for small print to be readable. */
    private suspend fun importPages(count: Int, load: (Int) -> Bitmap?): ImportedPages {
        val files = mutableListOf<String>()
        val texts = mutableListOf<String>()
        for (i in 0 until count) {
            val bmp = withContext(Dispatchers.IO) { load(i) } ?: continue
            val jpeg = withContext(Dispatchers.Default) { ReceiptRepository.toJpeg(bmp) }
            files += repo.storeJpeg(jpeg)
            val read = runCatching { recognizer.process(InputImage.fromBitmap(bmp, 0)).await() }.getOrNull()
            if (read != null) texts += RowBuilder.toText(read.textBlocks.flatMap { it.lines }.mapNotNull(::toOcrLine))
        }
        return ImportedPages(files, texts.filter { it.isNotBlank() }.joinToString("\n"))
    }

    /** Corner points run clockwise from the top left of the text, so they also give its angle. */
    private fun toOcrLine(line: Text.Line): OcrLine? {
        val p = line.cornerPoints?.takeIf { it.size == 4 } ?: return null
        val dx = (p[1].x - p[0].x).toFloat()
        val dy = (p[1].y - p[0].y).toFloat()
        return OcrLine(
            text = line.text,
            centerX = p.sumOf { it.x } / 4f,
            centerY = p.sumOf { it.y } / 4f,
            width = hypot(dx, dy),
            height = hypot((p[3].x - p[0].x).toFloat(), (p[3].y - p[0].y).toFloat()),
            angle = atan2(dy, dx),
        )
    }

    private fun decode(uri: Uri): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        // Limit by area, not by the longest side: halving a long, narrow receipt makes it unreadable.
        var sample = 1
        while (bounds.outWidth.toLong() * bounds.outHeight / (sample * sample) > MAX_PIXELS) sample *= 2
        val bmp = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
        bmp?.let { upright(it, rotationOf(uri)) }
    }.getOrNull()

    /** Cameras save photos sideways with a note saying how to turn them; the decoder ignores it. */
    private fun rotationOf(uri: Uri): Float = runCatching {
        context.contentResolver.openInputStream(uri)?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }
    }.getOrNull() ?: 0f

    private fun upright(bmp: Bitmap, degrees: Float): Bitmap =
        if (degrees == 0f) bmp
        else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(degrees) }, true)

    private fun renderPage(pdf: PdfRenderer, index: Int): Bitmap = pdf.openPage(index).use { page ->
        val scale = 3000f / maxOf(page.width, page.height)
        val bmp = Bitmap.createBitmap((page.width * scale).toInt(), (page.height * scale).toInt(), Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        bmp
    }

    private companion object {
        const val MAX_PIXELS = 16_000_000L
    }
}
