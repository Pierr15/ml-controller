package id.mlcontroller.link

import java.net.URLEncoder

/** Nama HP dan versi aplikasi ini, yang ditampilkan di jendela PC. Server sebelum 1.5.0 mengabaikannya. */
class PhoneIdentity(name: String, version: String) {
    val query = "&hp=${encode(name.trim().take(MAX_NAME_LENGTH))}&app=${encode(version)}"

    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8")

    private companion object {
        const val MAX_NAME_LENGTH = 40
    }
}
