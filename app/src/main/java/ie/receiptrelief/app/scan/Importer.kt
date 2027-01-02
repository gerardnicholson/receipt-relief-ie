package ie.receiptrelief.app.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.util.Log
import ie.receiptrelief.app.data.ReceiptRepository
import ie.receiptrelief.core.ocr.PaddleOcr
import ie.receiptrelief.core.ocr.PageReader
import ie.receiptrelief.core.ocr.PageText
import ie.receiptrelief.core.ocr.Picture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Result of importing pages: encrypted image files plus the text read from them. */
data class ImportedPages(
    val imageFiles: List<String>,
    val text: String,
    val boostedText: String = "",
    /** A page couldn't be read at all, e.g. because the phone ran out of memory. */
    val readFailed: Boolean = false,
)

/**
 * Turns scanned images or a PDF into encrypted JPEGs and reads their text on the phone with
 * PaddleOCR's open models, which are part of the app.
 */
class Importer(private val context: Context, private val repo: ReceiptRepository) {

    /** Loading the models takes a moment, so it waits for the first receipt. */
    private val reader by lazy { PageReader(PaddleOcr(asset("ocr/det.onnx"), asset("ocr/rec.onnx"))) }

    private fun asset(name: String) = context.assets.open(name).use { it.readBytes() }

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
        val texts = mutableListOf<PageText>()
        for (i in 0 until count) {
            val bmp = withContext(Dispatchers.IO) { load(i) } ?: continue
            val read = readPage(bmp)
            // Keep the photo the right way up, for viewing and for the export to Revenue.
            val upright = upright(bmp, 90f * (read?.quarterTurns ?: 0))
            val jpeg = withContext(Dispatchers.Default) { ReceiptRepository.toJpeg(upright) }
            files += repo.storeJpeg(jpeg)
            if (read != null) texts += read
        }
        return pagesOf(files, texts)
    }

    /** Reads photos that are already stored, for receipts saved with an older version of the app. */
    suspend fun readAgain(files: List<String>): ImportedPages {
        val texts = files.mapNotNull { name -> repo.loadBitmap(name, Int.MAX_VALUE)?.let { readPage(it) } }
        return pagesOf(files, texts)
    }

    private suspend fun readPage(bmp: Bitmap): PageText? = withContext(Dispatchers.Default) {
        runCatching { reader.read(bmp.toPicture()) }.onFailure { Log.w("Importer", "Couldn't read page", it) }.getOrNull()
    }

    private fun pagesOf(files: List<String>, texts: List<PageText>): ImportedPages {
        fun join(text: (PageText) -> String) = texts.map(text).filter { it.isNotBlank() }.joinToString("\n")
        return ImportedPages(files, join { it.text }, join { it.boostedText }, readFailed = texts.size < files.size)
    }

    private fun Bitmap.toPicture(): Picture {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)
        return Picture(width, height, pixels)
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
