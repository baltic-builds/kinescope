package android.os

/** Desktop shim for the device fields a diagnostic header prints. */
object Build {
    @JvmField val MODEL: String = System.getProperty("os.name", "Windows") + " " + System.getProperty("os.version", "")

    object VERSION {
        @JvmField val RELEASE: String = System.getProperty("os.version", "")
        @JvmField val SDK_INT: Int = 0
    }
}
