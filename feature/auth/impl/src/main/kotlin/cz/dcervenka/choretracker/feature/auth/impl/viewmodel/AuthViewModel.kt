package cz.dcervenka.choretracker.feature.auth.impl.viewmodel

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cz.dcervenka.choretracker.core.common.AppResult
import cz.dcervenka.choretracker.core.common.EmptyResult
import cz.dcervenka.choretracker.core.design.R
import cz.dcervenka.choretracker.core.domain.usecase.ClearPreviewModeUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ContinueInPreviewModeUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveAuthStateUseCase
import cz.dcervenka.choretracker.core.domain.usecase.SendPasswordResetEmailUseCase
import cz.dcervenka.choretracker.core.domain.usecase.SignInUseCase
import cz.dcervenka.choretracker.core.domain.usecase.SignUpUseCase
import cz.dcervenka.choretracker.core.model.auth.AuthState
import cz.dcervenka.choretracker.core.model.error.AppError
import cz.dcervenka.choretracker.feature.auth.impl.contract.AuthUiIntent
import cz.dcervenka.choretracker.feature.auth.impl.contract.AuthUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val application: Application,
    observeAuthStateUseCase: ObserveAuthStateUseCase,
    private val signInUseCase: SignInUseCase,
    private val signUpUseCase: SignUpUseCase,
    private val sendPasswordResetEmailUseCase: SendPasswordResetEmailUseCase,
    private val continueInPreviewModeUseCase: ContinueInPreviewModeUseCase,
    private val clearPreviewModeUseCase: ClearPreviewModeUseCase,
) : ViewModel() {

    private val mutableUiState = MutableStateFlow(AuthUiState())

    val uiState: StateFlow<AuthUiState> = combine(
        observeAuthStateUseCase(),
        mutableUiState,
    ) { authState, currentState ->
        currentState.copy(requiresConfiguration = authState is AuthState.RequiresConfiguration)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AuthUiState(),
    )

    init {
        // When the app starts signed out, this screen is the NavHost's start destination and its entry
        // stays under the signed-in app, so signing out returns to this ViewModel with the old form.
        observeAuthStateUseCase()
            .map { it is AuthState.Authenticated }
            .distinctUntilChanged()
            .drop(1)
            .filter { authenticated -> !authenticated }
            .onEach { mutableUiState.value = AuthUiState() }
            .launchIn(viewModelScope)
    }

    fun clearPreviewState() = clearPreviewModeUseCase()

    fun dispatch(intent: AuthUiIntent) {
        when (intent) {
            is AuthUiIntent.AuthModeChanged -> mutableUiState.update { current ->
                current.copy(
                    authMode = intent.value,
                    error = null,
                    workingMessage = null,
                    passwordResetSentTo = null,
                )
            }
            is AuthUiIntent.DisplayNameChanged -> mutableUiState.update { current ->
                current.copy(displayName = intent.value, error = null, workingMessage = null)
            }
            is AuthUiIntent.EmailChanged -> mutableUiState.update { current ->
                current.copy(email = intent.value, error = null, workingMessage = null, passwordResetSentTo = null)
            }
            is AuthUiIntent.PasswordChanged -> mutableUiState.update { current ->
                current.copy(password = intent.value, error = null, workingMessage = null)
            }
            AuthUiIntent.SignInClicked -> submit { state ->
                validateSignIn(state)?.let {
                    return@submit PreparedSubmission(
                        workingMessage = application.getString(R.string.auth_signing_in),
                        execute = { it },
                    )
                }
                PreparedSubmission(
                    workingMessage = application.getString(R.string.auth_signing_in),
                    execute = { signInUseCase(state.email.trim(), state.password) },
                )
            }
            is AuthUiIntent.ForgotPasswordClicked -> submit(isPasswordReset = true) { state ->
                PreparedSubmission(
                    workingMessage = application.getString(R.string.auth_sending_reset_link),
                    execute = { sendPasswordReset(state.email.trim(), intent.languageCode) },
                )
            }
            AuthUiIntent.SignUpClicked -> submit { state ->
                validateSignUp(state)?.let {
                    return@submit PreparedSubmission(
                        workingMessage = application.getString(R.string.auth_creating_account),
                        execute = { it },
                    )
                }
                PreparedSubmission(
                    workingMessage = application.getString(R.string.auth_creating_account),
                    execute = { signUpUseCase(state.email.trim(), state.password, state.displayName) },
                )
            }
            AuthUiIntent.ContinuePreviewClicked -> submit { state ->
                PreparedSubmission(
                    workingMessage = application.getString(R.string.auth_opening_preview),
                    execute = {
                        continueInPreviewModeUseCase(
                            state.displayName.ifBlank { application.getString(R.string.auth_preview_default_name) },
                        )
                    },
                )
            }
        }
    }

    private fun submit(isPasswordReset: Boolean = false, block: (AuthUiState) -> PreparedSubmission) {
        viewModelScope.launch {
            val currentState = mutableUiState.value
            val submission = block(currentState)
            mutableUiState.update { current ->
                current.copy(
                    isWorking = true,
                    isSendingPasswordReset = isPasswordReset,
                    error = null,
                    workingMessage = submission.workingMessage,
                    passwordResetSentTo = null,
                )
            }
            when (val result = submission.execute()) {
                is AppResult.Error -> {
                    mutableUiState.update { current ->
                        current.copy(error = result.error, workingMessage = null)
                    }
                }
                is AppResult.Success -> Unit
            }
            mutableUiState.update { current ->
                current.copy(isWorking = false, isSendingPasswordReset = false, workingMessage = null)
            }
        }
    }

    private suspend fun sendPasswordReset(email: String, languageCode: String): EmptyResult {
        if (email.isBlank()) return AppResult.Error(AppError.EMAIL_REQUIRED)
        val result = sendPasswordResetEmailUseCase(email, languageCode)
        if (result is AppResult.Success) {
            mutableUiState.update { if (it.email.trim() == email) it.copy(passwordResetSentTo = email) else it }
        }
        return result
    }

    private fun validateSignIn(state: AuthUiState): EmptyResult? = when {
        state.email.isBlank() -> AppResult.Error(AppError.EMAIL_REQUIRED)
        state.password.isBlank() -> AppResult.Error(AppError.PASSWORD_REQUIRED)
        else -> null
    }

    private fun validateSignUp(state: AuthUiState): EmptyResult? = when {
        state.displayName.isBlank() -> AppResult.Error(AppError.DISPLAY_NAME_REQUIRED)
        state.email.isBlank() -> AppResult.Error(AppError.EMAIL_REQUIRED)
        state.password.isBlank() -> AppResult.Error(AppError.PASSWORD_REQUIRED)
        else -> null
    }

    private data class PreparedSubmission(
        val workingMessage: String,
        val execute: suspend () -> EmptyResult,
    )
}
