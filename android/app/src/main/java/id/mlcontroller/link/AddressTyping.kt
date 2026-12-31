package id.mlcontroller.link

/**
 * Aturan mengetik alamat di keypad: titik muncul sendiri begitu satu bagian penuh, dan yang tidak mungkin
 * menjadi alamat IPv4 dengan port diabaikan. Selalu di ujung teks; menyisipkan di tengah tidak lewat sini.
 */
object AddressTyping {
    private const val PARTS = 4
    private const val PART_MAX = 255
    private const val PORT_MAX = 65535

    fun type(text: String, key: Char): String {
        // Nama komputer hasil tempel tidak punya aturan angka.
        if (text.any { !it.isDigit() && it != '.' && it != ':' }) return text + key
        if (':' in text) return typePort(text, key)

        val parts = text.split('.')
        val last = parts.last()
        val more = parts.size < PARTS
        return when (key) {
            ':' -> if (!more && last.isNotEmpty()) "$text:" else text
            '.' -> if (more && last.isNotEmpty()) "$text." else text
            else -> {
                val longer = last + key
                when {
                    last == "0" || longer.length > 3 || longer.toInt() > PART_MAX -> if (more) "$text.$key" else text
                    longer.length == 3 && more -> "$text$key."
                    else -> text + key
                }
            }
        }
    }

    private fun typePort(text: String, key: Char): String {
        // Bukan angka kalau pemakai menyisipkan titik atau titik dua lain di tengah alamat.
        val port = (text.substringAfter(':') + key).toIntOrNull() ?: return text
        return if (port in 1..PORT_MAX) text + key else text
    }

    /** Titik yang muncul sendiri ikut terhapus bersama angka sebelumnya. */
    fun delete(text: String): String = text.dropLast(if (FULL_PART.containsMatchIn(text)) 2 else 1)

    private val FULL_PART = Regex("[0-9]{3}\\.$")
}
