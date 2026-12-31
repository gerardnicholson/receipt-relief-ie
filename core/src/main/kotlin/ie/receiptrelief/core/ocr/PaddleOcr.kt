package ie.receiptrelief.core.ocr

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** Text found in one box, with how sure the model is (0 to 1). */
data class ReadText(val text: String, val confidence: Float, val box: TextBox)

/**
 * PaddleOCR's open PP-OCRv6 models, run on the device with ONNX Runtime: one model finds the lines
 * of text, the other reads each line.
 */
class PaddleOcr(detector: ByteArray, recognizer: ByteArray) : AutoCloseable {

    private val env = OrtEnvironment.getEnvironment().apply { setTelemetry(false) }
    private val detect = env.createSession(detector, OrtSession.SessionOptions())
    private val read = env.createSession(recognizer, OrtSession.SessionOptions())

    /**
     * What each output of the recognizer stands for. The model knows Chinese and Japanese too; only
     * characters an Irish receipt can contain are considered, so smudges aren't read as others.
     */
    private val letters: Map<Int, String> = buildMap {
        val all = checkNotNull(read.metadata.customMetadata["character"]) { "No character list in the model" }.split('\n')
        all.forEachIndexed { i, ch -> if (ch.length == 1 && ch[0].isExpected()) put(i + 1, ch) }
    }
    private val candidates = letters.keys.toIntArray()

    private fun Char.isExpected() = code in 33..126 || this in "€£ÁÉÍÓÚáéíóú"

    fun findBoxes(picture: Picture): List<TextBox> {
        val shortSide = minOf(picture.width, picture.height)
        val scale = max(1f, MIN_SHORT_SIDE.toFloat() / shortSide)
        val w = max(32, (picture.width * scale / 32).roundToInt() * 32)
        val h = max(32, (picture.height * scale / 32).roundToInt() * 32)
        val map = run(detect, picture.resized(w, h), w) { _, values -> FloatArray(w * h).also { values.get(it) } }
        val sx = picture.width.toFloat() / w
        val sy = picture.height.toFloat() / h
        return TextBoxes.find(map, w, h).map {
            it.copy(centerX = it.centerX * sx, centerY = it.centerY * sy, width = it.width * sx, height = it.height * sy)
        }
    }

    fun readBox(picture: Picture, box: TextBox): ReadText {
        val w = ceil(LINE_HEIGHT * box.width / box.height).toInt().coerceIn(8, MAX_LINE_WIDTH)
        val strip = picture.cropped(box, w, LINE_HEIGHT)
        return run(read, strip, max(w, MIN_LINE_WIDTH)) { shape, values ->
            val steps = shape[1].toInt()
            val classes = shape[2].toInt()
            val text = StringBuilder()
            var sure = 0f
            var last = 0
            for (t in 0 until steps) {
                var best = 0 // 0 means "no letter here"
                var bestScore = values.get(t * classes)
                for (c in candidates) {
                    val score = values.get(t * classes + c)
                    if (score > bestScore) {
                        best = c
                        bestScore = score
                    }
                }
                // The last class is the space.
                if (values.get(t * classes + classes - 1) > bestScore) {
                    best = classes - 1
                    bestScore = values.get(t * classes + best)
                }
                if (best != 0 && best != last) {
                    text.append(letters[best] ?: " ")
                    sure += bestScore
                }
                last = best
            }
            ReadText(text.toString().trim(), if (text.isEmpty()) 0f else sure / text.length, box)
        }
    }

    /** Feeds [picture] to a model, padded on the right to [width], and hands over its output. */
    private fun <T> run(session: OrtSession, picture: Picture, width: Int, use: (LongArray, FloatBuffer) -> T): T {
        val h = picture.height
        val data = FloatArray(3 * h * width)
        for (y in 0 until h) for (x in 0 until picture.width) {
            val p = picture.pixels[y * picture.width + x]
            val i = y * width + x
            // The models were trained on blue-green-red images scaled to -1..1.
            data[i] = (p and 255) / 127.5f - 1
            data[h * width + i] = (p shr 8 and 255) / 127.5f - 1
            data[2 * h * width + i] = (p shr 16 and 255) / 127.5f - 1
        }
        val shape = longArrayOf(1, 3, h.toLong(), width.toLong())
        return OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape).use { input ->
            session.run(mapOf(session.inputNames.first() to input)).use { result ->
                val out = result[0] as OnnxTensor
                use(out.info.shape, out.floatBuffer)
            }
        }
    }

    override fun close() {
        detect.close()
        read.close()
    }

    private companion object {
        const val MIN_SHORT_SIDE = 736
        const val LINE_HEIGHT = 48
        const val MIN_LINE_WIDTH = 320
        const val MAX_LINE_WIDTH = 3200
    }
}
