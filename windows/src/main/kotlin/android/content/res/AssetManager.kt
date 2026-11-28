package android.content.res

import java.io.FileNotFoundException
import java.io.InputStream

/** Desktop shim: assets are classpath resources under `/assets/`. A missing one is an IOException, as on Android. */
class AssetManager {
    @Throws(java.io.IOException::class)
    fun open(fileName: String): InputStream =
        AssetManager::class.java.getResourceAsStream("/assets/$fileName")
            ?: throw FileNotFoundException("asset $fileName")
}
