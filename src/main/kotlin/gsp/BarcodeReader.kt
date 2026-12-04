package gsp

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.awt.image.BufferedImage

/** Reads a QR code or barcode from a picture. */
object BarcodeReader {
    /** The text of the first code found, or null when there is none. */
    fun read(image: BufferedImage): String? {
        val work = if (maxOf(image.width, image.height) > 2400) ImageTools.scaled(image, 2400) else image
        val w = work.width
        val h = work.height
        val pixels = work.getRGB(0, 0, w, h, null, 0, w)
        val hints = mapOf<DecodeHintType, Any>(DecodeHintType.TRY_HARDER to true, DecodeHintType.ALSO_INVERTED to true)
        return try {
            MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, pixels))), hints).text
        } catch (e: Exception) {
            null
        }
    }
}
