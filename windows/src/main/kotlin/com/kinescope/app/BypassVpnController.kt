package com.kinescope.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * State of the YouTube route. On the phone this is the VPN tunnel that carries the YouTube app; on Windows it is the long-lived
 * engine that "Watch YouTube" points a browser window at. The name is kept so the shared bypass code reads the same on both.
 * [errorKey] is a string name (see `Str`), not a resource id.
 */
data class BypassVpnUiState(
    val starting: Boolean = false,
    val active: Boolean = false,
    val errorKey: String? = null
)

object BypassVpnController {
    private val mutable = MutableStateFlow(BypassVpnUiState())
    val state: StateFlow<BypassVpnUiState> = mutable.asStateFlow()

    fun update(change: (BypassVpnUiState) -> BypassVpnUiState) {
        mutable.update(change)
    }
}
