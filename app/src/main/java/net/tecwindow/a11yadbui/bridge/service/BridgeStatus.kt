package net.tecwindow.a11yadbui.bridge.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

sealed interface BridgeState {
    data object Stopped : BridgeState
    data object Running : BridgeState
    data class Failed(val reason: String) : BridgeState
}

/** The bridge's real state, published by [BridgeService] for the UI. */
object BridgeStatus {
    private val mutableState = MutableStateFlow<BridgeState>(BridgeState.Stopped)
    val state: StateFlow<BridgeState> = mutableState

    internal fun set(state: BridgeState) {
        mutableState.value = state
    }
}
