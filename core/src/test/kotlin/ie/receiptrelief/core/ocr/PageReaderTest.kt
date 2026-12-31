package ie.receiptrelief.core.ocr

import ie.receiptrelief.core.ReceiptParser
import java.io.File
import java.time.LocalDate
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/** Runs the real models on an invented claim form, photographed in poor light. */
class PageReaderTest {
    private val models = File("../app/src/main/assets/ocr")
    private val form = ImageIO.read(checkNotNull(javaClass.getResource("/claim-form.jpg"))).let {
        Picture(it.width, it.height, it.getRGB(0, 0, it.width, it.height, null, 0, it.width))
    }

    @Test
    fun readsAFormWhicheverWayUpItIs() {
        PaddleOcr(File(models, "det.onnx").readBytes(), File(models, "rec.onnx").readBytes()).use { ocr ->
            for (turns in 0..3) {
                val page = PageReader(ocr).read(form.turned(turns))
                assertEquals((4 - turns) % 4, page.quarterTurns, "turned $turns")
                val r = ReceiptParser.parseAll(listOf(page.text, page.boostedText), LocalDate.of(2026, 12, 31))
                assertEquals(LocalDate.of(2026, 9, 3), r.date, "turned $turns")
                assertEquals(2345L, r.amountCents, "turned $turns")
                assertEquals("Sampletown Pharmacy Ltd", r.provider, "turned $turns")
            }
        }
    }
}
