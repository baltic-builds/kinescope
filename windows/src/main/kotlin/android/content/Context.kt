package android.content

import android.content.res.AssetManager
import android.content.res.Resources
import java.io.File

/**
 * Desktop shim for the few android.content.Context members the shared Kinescope core uses: where private files live, named
 * preference stores, string arrays and bundled assets. It is NOT a general Context: anything beyond this (services, resources, system managers) is deliberately
 * missing so a shared file that needs it fails to compile here instead of misbehaving at run time (see ANDROID_SHIM.md).
 */
abstract class Context {
    abstract val filesDir: File
    abstract val cacheDir: File
    abstract val resources: Resources
    abstract val assets: AssetManager
    abstract fun getSharedPreferences(name: String, mode: Int): SharedPreferences

    open val applicationContext: Context get() = this
    open val packageName: String get() = "com.kinescope.app"

    companion object {
        const val MODE_PRIVATE: Int = 0
    }
}
