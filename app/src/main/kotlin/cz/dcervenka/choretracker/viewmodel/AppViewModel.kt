package cz.dcervenka.choretracker.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cz.dcervenka.choretracker.core.domain.usecase.MarkIntroSeenUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveStartupDestinationUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveThemeSettingsUseCase
import cz.dcervenka.choretracker.core.model.app.StartupDestination
import cz.dcervenka.choretracker.core.model.settings.ThemeSettings
import cz.dcervenka.choretracker.navigation.RootDestination
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AppViewModel @Inject constructor(
    observeStartupDestinationUseCase: ObserveStartupDestinationUseCase,
    observeThemeSettingsUseCase: ObserveThemeSettingsUseCase,
    markIntroSeenUseCase: MarkIntroSeenUseCase,
) : ViewModel() {
    internal val rootDestination: StateFlow<RootDestination> = observeStartupDestinationUseCase()
        .map { destination ->
            when (destination) {
                StartupDestination.INTRO -> RootDestination.Intro
                StartupDestination.AUTH -> RootDestination.Auth
                StartupDestination.ONBOARDING -> RootDestination.Onboarding
                StartupDestination.MAIN -> RootDestination.Main
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = RootDestination.Loading,
        )

    internal val themeSettings: StateFlow<ThemeSettings> = observeThemeSettingsUseCase()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ThemeSettings(),
        )

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    init {
        viewModelScope.launch {
            rootDestination.first { it != RootDestination.Loading }
            _isReady.value = true
        }
        // Someone who updated while signed in already knows the app, so signing out later skips the intro.
        viewModelScope.launch {
            rootDestination.first { it == RootDestination.Onboarding || it == RootDestination.Main }
            markIntroSeenUseCase()
        }
    }
}
