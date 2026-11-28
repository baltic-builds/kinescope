package android.annotation

/** Desktop shim: lint does not exist here, the annotation only has to compile (see ANDROID_SHIM.md). */
@Retention(AnnotationRetention.SOURCE)
annotation class SuppressLint(vararg val value: String)
