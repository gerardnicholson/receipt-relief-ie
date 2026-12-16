package ie.receiptrelief.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import ie.receiptrelief.app.security.Crypto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

class ReceiptRepository(
    context: Context,
    private val dao: ReceiptDao,
    private val crypto: Crypto,
) {
    private val imageDir = File(context.filesDir, "receipts").apply { mkdirs() }

    val receipts = dao.observeAll()

    suspend fun all() = dao.all()
    suspend fun byId(id: Long) = dao.byId(id)

    suspend fun save(receipt: ReceiptEntity): Long = withContext(Dispatchers.IO) {
        val id = dao.upsert(receipt)
        if (receipt.id != 0L) receipt.id else id
    }

    /** Deletes the record and securely removes its images. */
    suspend fun delete(receipt: ReceiptEntity) = withContext(Dispatchers.IO) {
        receipt.imageFiles.forEach { deleteImage(it) }
        dao.delete(receipt)
    }

    fun deleteImage(name: String) {
        val f = File(imageDir, name)
        if (f.exists()) {
            runCatching { f.writeBytes(ByteArray(f.length().toInt())) } // overwrite before delete
            f.delete()
        }
    }

    /** Stores a JPEG encrypted and returns its file name. */
    suspend fun storeJpeg(jpeg: ByteArray): String = withContext(Dispatchers.IO) {
        val name = UUID.randomUUID().toString() + ".enc"
        crypto.writeEncrypted(File(imageDir, name), jpeg)
        name
    }

    suspend fun loadJpeg(name: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching { crypto.readEncrypted(File(imageDir, name)) }.getOrNull()
    }

    suspend fun loadBitmap(name: String, maxSide: Int = 1600): Bitmap? = loadJpeg(name)?.let { bytes ->
        withContext(Dispatchers.Default) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }

    companion object {
        /** Revenue's Receipts Tracker accepts files up to 2 MB; keep well under that. */
        const val MAX_BYTES = 1_900_000

        fun toJpeg(bitmap: Bitmap, maxSide: Int = 2200): ByteArray {
            val scale = minOf(1f, maxSide.toFloat() / maxOf(bitmap.width, bitmap.height))
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
            } else bitmap
            var quality = 88
            var out: ByteArray
            do {
                out = ByteArrayOutputStream().use { s -> scaled.compress(Bitmap.CompressFormat.JPEG, quality, s); s.toByteArray() }
                quality -= 10
            } while (out.size > MAX_BYTES && quality > 30)
            return out
        }
    }
}
