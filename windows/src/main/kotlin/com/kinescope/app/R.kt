package com.kinescope.app

/**
 * Desktop stand-in for the Android `R` class, only for the ids the SHARED core files use. Desktop screens look strings up by name
 * (see `Str`), so nothing else belongs here; adding an id means the shared code started to need one more resource.
 */
object R {
    object array {
        const val strategy_flowers: Int = 1
    }
}
