package com.lumora.player

import kotlinx.coroutines.flow.StateFlow

/**
 * The first stable UI-state seam for the repository split.
 *
 * Existing Compose call sites still use the compatibility properties on AppVM during 7c; new
 * screens can collect this state without reaching into persistence or service implementations.
 */
data class AppUiState(
    val settings: SettingsState,
    val sources: SourcesState,
    val library: LibraryState,
    val downloads: List<Download>,
    val player: PlayerControllerState
)

typealias AppUiStateFlow = StateFlow<AppUiState>
