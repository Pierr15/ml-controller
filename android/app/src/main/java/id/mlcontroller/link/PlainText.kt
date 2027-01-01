package id.mlcontroller.link

import java.text.Normalizer

/**
 * Tulisan yang bisa diketikkan di MuMu: hanya yang ada di keyboard biasa. [complete] false kalau ada yang terpaksa
 * dibuang, misalnya emoji.
 */
class PlainText private constructor(val text: String, val complete: Boolean) {
    companion object {
        const val MAX_LENGTH = 200

        /** Tanda baca yang sering diganti sendiri oleh keyboard HP. Sisanya, seperti é dan …, diurai Normalizer. */
        private val LOOKALIKES = mapOf(
            '‘' to '\'', '’' to '\'', '“' to '"', '”' to '"', '–' to '-', '—' to '-', '\n' to ' ', '\t' to ' ',
        )

        fun of(typed: CharSequence): PlainText {
            val apart = Normalizer.normalize(typed, Normalizer.Form.NFKD)
                .filterNot { Character.getType(it) == Character.NON_SPACING_MARK.toInt() }
                .map { LOOKALIKES[it] ?: it }
            val kept = apart.filter { it in ' '..'~' }
            return PlainText(kept.joinToString("").take(MAX_LENGTH), complete = kept.size == apart.size)
        }
    }
}
