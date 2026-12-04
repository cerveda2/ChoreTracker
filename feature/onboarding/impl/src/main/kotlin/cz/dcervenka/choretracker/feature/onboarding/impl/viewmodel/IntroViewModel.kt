package cz.dcervenka.choretracker.feature.onboarding.impl.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cz.dcervenka.choretracker.core.domain.usecase.MarkIntroSeenUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class IntroViewModel @Inject constructor(
    private val markIntroSeenUseCase: MarkIntroSeenUseCase,
) : ViewModel() {

    // The root navigation reacts to the flag and moves on to sign-in.
    fun finish() {
        viewModelScope.launch { markIntroSeenUseCase() }
    }
}
