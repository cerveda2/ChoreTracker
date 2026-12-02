package cz.dcervenka.choretracker.viewmodel

import com.google.common.truth.Truth.assertThat
import cz.dcervenka.choretracker.core.domain.usecase.MarkIntroSeenUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveStartupDestinationUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveThemeSettingsUseCase
import cz.dcervenka.choretracker.core.model.app.StartupDestination
import cz.dcervenka.choretracker.core.model.settings.ThemeSettings
import cz.dcervenka.choretracker.core.test.rule.TestCoroutineRule
import cz.dcervenka.choretracker.navigation.RootDestination
import io.mockk.MockKAnnotations
import io.mockk.coVerify
import io.mockk.every
import io.mockk.impl.annotations.MockK
import io.mockk.impl.annotations.RelaxedMockK
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class AppViewModelTest {

    @get:Rule
    val coroutineRule = TestCoroutineRule(startPaused = true)

    @MockK
    lateinit var observeStartupDestinationUseCase: ObserveStartupDestinationUseCase

    @MockK
    lateinit var observeThemeSettingsUseCase: ObserveThemeSettingsUseCase

    @RelaxedMockK
    lateinit var markIntroSeenUseCase: MarkIntroSeenUseCase

    private val startupFlow = MutableStateFlow(StartupDestination.AUTH)
    private val themeSettingsFlow = MutableStateFlow(ThemeSettings())

    @Before
    fun setUp() {
        MockKAnnotations.init(this)
        startupFlow.value = StartupDestination.AUTH
        every { observeStartupDestinationUseCase() } returns startupFlow
        every { observeThemeSettingsUseCase() } returns themeSettingsFlow
    }

    @Test
    fun `maps startup destination flow into root destination`() = runTest(coroutineRule.dispatcher) {
        val viewModel = AppViewModel(
            observeStartupDestinationUseCase = observeStartupDestinationUseCase,
            observeThemeSettingsUseCase = observeThemeSettingsUseCase,
            markIntroSeenUseCase = markIntroSeenUseCase,
        )

        assertThat(viewModel.rootDestination.value).isEqualTo(RootDestination.Loading)

        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.rootDestination.collect {}
        }
        advanceUntilIdle()

        assertThat(viewModel.rootDestination.value).isEqualTo(RootDestination.Auth)

        startupFlow.value = StartupDestination.ONBOARDING
        advanceUntilIdle()
        assertThat(viewModel.rootDestination.value).isEqualTo(RootDestination.Onboarding)

        startupFlow.value = StartupDestination.MAIN
        advanceUntilIdle()
        assertThat(viewModel.rootDestination.value).isEqualTo(RootDestination.Main)
    }

    @Test
    fun `marks the intro seen once the user is signed in`() = runTest(coroutineRule.dispatcher) {
        startupFlow.value = StartupDestination.INTRO
        val viewModel = AppViewModel(
            observeStartupDestinationUseCase = observeStartupDestinationUseCase,
            observeThemeSettingsUseCase = observeThemeSettingsUseCase,
            markIntroSeenUseCase = markIntroSeenUseCase,
        )
        advanceUntilIdle()
        assertThat(viewModel.rootDestination.value).isEqualTo(RootDestination.Intro)
        coVerify(exactly = 0) { markIntroSeenUseCase() }

        startupFlow.value = StartupDestination.MAIN
        advanceUntilIdle()
        coVerify(exactly = 1) { markIntroSeenUseCase() }
    }

    @Test
    fun `isReady is false before first non-loading destination`() = runTest(coroutineRule.dispatcher) {
        val viewModel = AppViewModel(
            observeStartupDestinationUseCase = observeStartupDestinationUseCase,
            observeThemeSettingsUseCase = observeThemeSettingsUseCase,
            markIntroSeenUseCase = markIntroSeenUseCase,
        )

        assertThat(viewModel.isReady.value).isFalse()
    }

    @Test
    fun `isReady becomes true as soon as first non-loading destination arrives`() = runTest(coroutineRule.dispatcher) {
        val viewModel = AppViewModel(
            observeStartupDestinationUseCase = observeStartupDestinationUseCase,
            observeThemeSettingsUseCase = observeThemeSettingsUseCase,
            markIntroSeenUseCase = markIntroSeenUseCase,
        )

        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.rootDestination.collect {}
        }
        advanceUntilIdle()

        assertThat(viewModel.isReady.value).isTrue()
        assertThat(viewModel.rootDestination.value).isEqualTo(RootDestination.Auth)
    }
}
