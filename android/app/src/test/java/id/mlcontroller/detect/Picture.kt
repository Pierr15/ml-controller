package id.mlcontroller.detect

import id.mlcontroller.pad.HudIcon
import id.mlcontroller.pad.IconMatch
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.math.hypot

/** Gambar untuk tes: piksel 0xAARRGGBB baris demi baris. */
class Picture(val width: Int, val height: Int, val argb: IntArray) {
    fun detectWith(detector: HudDetector) = detector.detect(argb, width, height)

    /** Diperbesar atau diperkecil dengan interpolasi bilinear. */
    fun resized(toWidth: Int, toHeight: Int) = Picture(toWidth, toHeight, IntArray(toWidth * toHeight) { i ->
        sample((i % toWidth + 0.5f) * width / toWidth, (i / toWidth + 0.5f) * height / toHeight)
    })

    fun toned(tone: (Int) -> Int) = Picture(width, height, IntArray(argb.size) { i ->
        color { shift -> tone(argb[i] shr shift and 255).coerceIn(0, 255) }
    })

    /**
     * Pindahkan lingkaran berjari-jari [radius] di sekitar ikon [icon] ke ([toX], [toY]) dengan ukuran [scale]
     * dan ketebalan [opacity], lalu tutup tempat lamanya dengan warna di sekelilingnya.
     */
    fun moving(icon: HudIcon, radius: Int, toX: Int, toY: Int, scale: Float = 1f, opacity: Float = 1f): Picture {
        val out = without(icon, radius)
        val reach = (radius * scale).toInt()
        for (y in toY - reach..toY + reach) for (x in toX - reach..toX + reach) {
            if (hypot((x - toX).toFloat(), (y - toY).toFloat()) > reach) continue
            val from = sample(icon.x + 0.5f + (x - toX) / scale, icon.y + 0.5f + (y - toY) / scale)
            val old = out.argb[y * width + x]
            out.argb[y * width + x] = color { shift ->
                ((from shr shift and 255) * opacity + (old shr shift and 255) * (1 - opacity)).toInt()
            }
        }
        return out
    }

    fun without(icon: HudIcon, radius: Int): Picture {
        val out = Picture(width, height, argb.copyOf())
        val fill = argb[(icon.y - radius - 4).coerceAtLeast(0) * width + (icon.x - radius - 4).coerceAtLeast(0)]
        for (y in (icon.y - radius).coerceAtLeast(0)..(icon.y + radius).coerceAtMost(height - 1)) {
            for (x in (icon.x - radius).coerceAtLeast(0)..(icon.x + radius).coerceAtMost(width - 1)) {
                if (hypot((x - icon.x).toFloat(), (y - icon.y).toFloat()) <= radius) out.argb[y * width + x] = fill
            }
        }
        return out
    }

    private fun sample(x: Float, y: Float): Int {
        val left = (x - 0.5f).coerceIn(0f, width - 1.001f)
        val top = (y - 0.5f).coerceIn(0f, height - 1.001f)
        val i = top.toInt() * width + left.toInt()
        val fx = left - left.toInt()
        val fy = top - top.toInt()
        val right = if (left.toInt() + 1 < width) 1 else 0
        val below = if (top.toInt() + 1 < height) width else 0
        return color { shift ->
            val a = (argb[i] shr shift and 255) * (1 - fx) + (argb[i + right] shr shift and 255) * fx
            val b = (argb[i + below] shr shift and 255) * (1 - fx) + (argb[i + below + right] shr shift and 255) * fx
            (a * (1 - fy) + b * fy + 0.5f).toInt()
        }
    }

    private inline fun color(channel: (Int) -> Int) =
        (255 shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)

    companion object {
        /** Tes dijalankan Gradle dari folder modul `app`. */
        fun read(file: File): Picture {
            // Kelas gambar Java tidak ada di android.jar, tetapi ada di JVM yang menjalankan tes.
            val image = Class.forName("javax.imageio.ImageIO").getMethod("read", File::class.java).invoke(null, file)
                ?: error("bukan gambar: $file")
            val type = image.javaClass
            val int = Int::class.javaPrimitiveType
            val width = type.getMethod("getWidth").invoke(image) as Int
            val height = type.getMethod("getHeight").invoke(image) as Int
            val getRgb = type.getMethod("getRGB", int, int, int, int, IntArray::class.java, int, int)
            return Picture(width, height, getRgb.invoke(image, 0, 0, width, height, null, 0, width) as IntArray)
        }

        fun detector() = HudDetector(File("src/main/res/raw/ikon_ml.bin").readBytes())

        /**
         * Screenshot layar atur HUD 1920×1080 dengan susunan bawaan; letak ikonnya ada di [HudIcon]. Gambarnya milik
         * Moonton, jadi tidak ada di repositori, dan tes yang memakainya dilewati kalau berkasnya tidak ada.
         */
        fun original(): Picture {
            val file = File("../../lokal/ml_default.jpg")
            assumeTrue("tidak ada screenshot HUD di $file", file.exists())
            return read(file)
        }

        /** Jarak hasil ke letak yang benar, dalam piksel di gambar 1920×1080. */
        fun IconMatch.missBy(x: Float, y: Float) =
            hypot(this.x * HudIcon.SOURCE_WIDTH - x, this.y * HudIcon.SOURCE_HEIGHT - y)
    }
}
