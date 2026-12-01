package cz.dcervenka.choretracker.feature.auth.impl.viewmodel

import android.app.Application
import com.google.common.truth.Truth.assertThat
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
import cz.dcervenka.choretracker.core.test.mock.sampleAuthenticatedState
import cz.dcervenka.choretracker.core.test.rule.TestCoroutineRule
import cz.dcervenka.choretracker.feature.auth.impl.contract.AuthMode
import cz.dcervenka.choretracker.feature.auth.impl.contract.AuthUiIntent
import cz.dcervenka.choretracker.feature.auth.impl.contract.AuthUiState
import io.mockk.MockKAnnotations
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.impl.annotations.MockK
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class AuthViewModelTest {

    @get:Rule
    val coroutineRule = TestCoroutineRule(startPaused = true)

    @MockK
    lateinit var observeAuthStateUseCase: ObserveAuthStateUseCase

    @MockK
    lateinit var application: Application

    @MockK
    lateinit var signInUseCase: SignInUseCase

    @MockK
    lateinit var signUpUseCase: SignUpUseCase

    @MockK
    lateinit var sendPasswordResetEmailUseCase: SendPasswordResetEmailUseCase

    @MockK
    lateinit var continueInPreviewModeUseCase: ContinueInPreviewModeUseCase

    @MockK
    lateinit var clearPreviewModeUseCase: ClearPreviewModeUseCase

    private val authStateFlow = MutableStateFlow<AuthState>(sampleAuthenticatedState())

    @Before
    fun setUp() {
        MockKAnnotations.init(this)
        authStateFlow.value = sampleAuthenticatedState()
        every { observeAuthStateUseCase() } returns authStateFlow
        every { application.getString(R.string.auth_signing_in) } returns "Signing in"
        every { application.getString(R.string.auth_creating_account) } returns "Creating account"
        every { application.getString(R.string.auth_opening_preview) } returns "Opening preview"
        every { application.getString(R.string.auth_preview_default_name) } returns "Preview User"
        every { application.getString(R.string.auth_sending_reset_link) } returns "Sending reset link"
        coEvery { signInUseCase(any(), any()) } returns AppResult.Success(Unit)
        coEvery { sendPasswordResetEmailUseCase(any(), any()) } returns AppResult.Success(Unit)
        coEvery { signUpUseCase(any(), any(), any()) } returns AppResult.Success(Unit)
        coEvery { continueInPreviewModeUseCase(any()) } returns AppResult.Success(Unit)
        every { clearPreviewModeUseCase() } returns Unit
    }

    @Test
    fun `sign in error updates ui state with error`() = runTest(coroutineRule.dispatcher) {
        coEvery { signInUseCase("dana@example.com", "wrong-password") } returns AppResult.Error(AppError.INVALID_CREDENTIALS)
        val viewModel = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        assertThat(viewModel.uiState.value.error).isNull()

        viewModel.dispatch(AuthUiIntent.EmailChanged("dana@example.com"))
        advanceUntilIdle()
        assertThat(viewModel.uiState.value.email).isEqualTo("dana@example.com")

        viewModel.dispatch(AuthUiIntent.PasswordChanged("wrong-password"))
        advanceUntilIdle()
        assertThat(viewModel.uiState.value.password).isEqualTo("wrong-password")

        viewModel.dispatch(AuthUiIntent.SignInClicked)
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.isWorking).isFalse()
        assertThat(viewModel.uiState.value.error).isEqualTo(AppError.INVALID_CREDENTIALS)
        coVerify { signInUseCase("dana@example.com", "wrong-password") }
    }

    @Test
    fun `continue preview uses fallback display name when blank`() = runTest(coroutineRule.dispatcher) {
        val viewModel = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.dispatch(AuthUiIntent.ContinuePreviewClicked)
        advanceUntilIdle()

        coVerify { continueInPreviewModeUseCase("Preview User") }
    }

    @Test
    fun `sign up with missing email and password surfaces validation instead of calling use case`() =
        runTest(coroutineRule.dispatcher) {
            val viewModel = createViewModel()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.collect {}
            }

            viewModel.dispatch(AuthUiIntent.DisplayNameChanged("David"))
            advanceUntilIdle()

            viewModel.dispatch(AuthUiIntent.SignUpClicked)
            advanceUntilIdle()

            assertThat(viewModel.uiState.value.error).isEqualTo(AppError.EMAIL_REQUIRED)
            coVerify(exactly = 0) {
                signUpUseCase(any(), any(), any())
            }
        }

    @Test
    fun `sign up with missing display name is rejected before submission`() = runTest(coroutineRule.dispatcher) {
        val viewModel = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.dispatch(AuthUiIntent.EmailChanged("dana@example.com"))
        advanceUntilIdle()
        viewModel.dispatch(AuthUiIntent.PasswordChanged("password123"))
        advanceUntilIdle()

        viewModel.dispatch(AuthUiIntent.SignUpClicked)
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.error).isEqualTo(AppError.DISPLAY_NAME_REQUIRED)
        coVerify(exactly = 0) { signUpUseCase(any(), any(), any()) }
    }

    @Test
    fun `forgot password sends a reset link to the entered email and says so`() = runTest(coroutineRule.dispatcher) {
        val viewModel = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.dispatch(AuthUiIntent.EmailChanged("dana@example.com"))
        viewModel.dispatch(AuthUiIntent.ForgotPasswordClicked("cs"))
        advanceUntilIdle()

        coVerify(exactly = 1) { sendPasswordResetEmailUseCase("dana@example.com", "cs") }
        assertThat(viewModel.uiState.value.passwordResetSentTo).isEqualTo("dana@example.com")
        assertThat(viewModel.uiState.value.isWorking).isFalse()

        viewModel.dispatch(AuthUiIntent.EmailChanged("dana@example.cz"))
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.passwordResetSentTo).isNull()
    }

    @Test
    fun `forgot password trims the entered email`() = runTest(coroutineRule.dispatcher) {
        val viewModel = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.dispatch(AuthUiIntent.EmailChanged(" dana@example.com "))
        viewModel.dispatch(AuthUiIntent.ForgotPasswordClicked("cs"))
        advanceUntilIdle()

        coVerify(exactly = 1) { sendPasswordResetEmailUseCase("dana@example.com", "cs") }
        assertThat(viewModel.uiState.value.passwordResetSentTo).isEqualTo("dana@example.com")
    }

    @Test
    fun `sign in and sign up trim the entered email but not the password`() = runTest(coroutineRule.dispatcher) {
        val viewModel = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.dispatch(AuthUiIntent.EmailChanged(" dana@example.com "))
        viewModel.dispatch(AuthUiIntent.PasswordChanged(" password123 "))
        viewModel.dispatch(AuthUiIntent.DisplayNameChanged("Dana"))
        viewModel.dispatch(AuthUiIntent.SignInClicked)
        advanceUntilIdle()
        viewModel.dispatch(AuthUiIntent.SignUpClicked)
        advanceUntilIdle()

        coVerify(exactly = 1) { signInUseCase("dana@example.com", " password123 ") }
        coVerify(exactly = 1) { signUpUseCase("dana@example.com", " password123 ", "Dana") }
    }

    @Test
    fun `forgot password shows no confirmation once the email changed while sending`() = runTest(
        coroutineRule.dispatcher,
    ) {
        val sent = CompletableDeferred<EmptyResult>()
        coEvery { sendPasswordResetEmailUseCase(any(), any()) } coAnswers { sent.await() }
        val viewModel = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.dispatch(AuthUiIntent.EmailChanged("dana@example.com"))
        viewModel.dispatch(AuthUiIntent.ForgotPasswordClicked("cs"))
        advanceUntilIdle()
        assertThat(viewModel.uiState.value.isSendingPasswordReset).isTrue()

        viewModel.dispatch(AuthUiIntent.EmailChanged("dana@example.cz"))
        sent.complete(AppResult.Success(Unit))
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.passwordResetSentTo).isNull()
        assertThat(viewModel.uiState.value.isSendingPasswordReset).isFalse()
        assertThat(viewModel.uiState.value.isWorking).isFalse()
    }

    @Test
    fun `forgot password without an email asks for one instead of sending`() = runTest(coroutineRule.dispatcher) {
        val viewModel = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.dispatch(AuthUiIntent.ForgotPasswordClicked("cs"))
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.error).isEqualTo(AppError.EMAIL_REQUIRED)
        assertThat(viewModel.uiState.value.passwordResetSentTo).isNull()
        coVerify(exactly = 0) { sendPasswordResetEmailUseCase(any(), any()) }
    }

    @Test
    fun `forgot password failure shows the error and no confirmation`() = runTest(coroutineRule.dispatcher) {
        coEvery { sendPasswordResetEmailUseCase(any(), any()) } returns AppResult.Error(AppError.NETWORK)
        val viewModel = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        viewModel.dispatch(AuthUiIntent.EmailChanged("dana@example.com"))
        viewModel.dispatch(AuthUiIntent.ForgotPasswordClicked("cs"))
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.error).isEqualTo(AppError.NETWORK)
        assertThat(viewModel.uiState.value.passwordResetSentTo).isNull()
    }

    @Test
    fun `requires configuration mirrors auth state`() = runTest(coroutineRule.dispatcher) {
        val viewModel = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }

        assertThat(viewModel.uiState.value.requiresConfiguration).isFalse()

        authStateFlow.value = AuthState.RequiresConfiguration
        advanceUntilIdle()

        assertThat(viewModel.uiState.value.requiresConfiguration).isTrue()
    }

    @Test
    fun `signing out after a sign up resets the form`() = runTest(coroutineRule.dispatcher) {
        authStateFlow.value = AuthState.SignedOut
        val viewModel = createViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        viewModel.dispatch(AuthUiIntent.AuthModeChanged(AuthMode.SIGN_UP))
        viewModel.dispatch(AuthUiIntent.DisplayNameChanged("Dana"))
        viewModel.dispatch(AuthUiIntent.EmailChanged("dana@example.com"))
        viewModel.dispatch(AuthUiIntent.PasswordChanged("password123"))
        advanceUntilIdle()

        authStateFlow.value = sampleAuthenticatedState()
        advanceUntilIdle()
        assertThat(viewModel.uiState.value.email).isEqualTo("dana@example.com")

        authStateFlow.value = AuthState.SignedOut
        advanceUntilIdle()

        assertThat(viewModel.uiState.value).isEqualTo(AuthUiState())
    }
}

private fun AuthViewModelTest.createViewModel() = AuthViewModel(
    application = application,
    observeAuthStateUseCase = observeAuthStateUseCase,
    signInUseCase = signInUseCase,
    signUpUseCase = signUpUseCase,
    sendPasswordResetEmailUseCase = sendPasswordResetEmailUseCase,
    continueInPreviewModeUseCase = continueInPreviewModeUseCase,
    clearPreviewModeUseCase = clearPreviewModeUseCase,
)
