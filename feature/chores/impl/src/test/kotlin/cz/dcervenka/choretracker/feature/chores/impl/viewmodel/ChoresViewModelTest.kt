package cz.dcervenka.choretracker.feature.chores.impl.viewmodel

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import cz.dcervenka.choretracker.core.common.AppResult
import cz.dcervenka.choretracker.core.domain.usecase.AddChoreUseCase
import cz.dcervenka.choretracker.core.domain.usecase.AddPersonalChoreUseCase
import cz.dcervenka.choretracker.core.domain.usecase.DeleteChoreUseCase
import cz.dcervenka.choretracker.core.domain.usecase.DeleteCompletionUseCase
import cz.dcervenka.choretracker.core.domain.usecase.LogCompletionUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveAuthStateUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveChoresUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveCompletedChoreIdsUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveCurrentHouseholdUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveMembersUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveMutedReminderChoresUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObservePersonalChoresUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObservePersonalStaleChoresUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveReminderSettingsUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveStaleChoresUseCase
import cz.dcervenka.choretracker.core.domain.usecase.SendChoreRequestsUseCase
import cz.dcervenka.choretracker.core.domain.usecase.SetChoreReminderMutedUseCase
import cz.dcervenka.choretracker.core.domain.usecase.UpdateChoreActiveUseCase
import cz.dcervenka.choretracker.core.domain.usecase.UpdateChoreCategoryUseCase
import cz.dcervenka.choretracker.core.domain.usecase.UpdateChoreGroupUseCase
import cz.dcervenka.choretracker.core.domain.usecase.UpdateChoreNameUseCase
import cz.dcervenka.choretracker.core.domain.usecase.UpdateChoreRotationUseCase
import cz.dcervenka.choretracker.core.domain.usecase.UpdateChoreScheduleUseCase
import cz.dcervenka.choretracker.core.model.auth.AppUser
import cz.dcervenka.choretracker.core.model.auth.AuthState
import cz.dcervenka.choretracker.core.model.chore.Chore
import cz.dcervenka.choretracker.core.model.chore.ChoreCategory
import cz.dcervenka.choretracker.core.model.chore.ChoreSchedule
import cz.dcervenka.choretracker.core.model.error.AppError
import cz.dcervenka.choretracker.core.model.household.Household
import cz.dcervenka.choretracker.core.model.household.HouseholdMember
import cz.dcervenka.choretracker.core.model.settings.ReminderSettings
import cz.dcervenka.choretracker.core.model.stats.ChoreStaleness
import cz.dcervenka.choretracker.core.test.mock.sampleAuthenticatedState
import cz.dcervenka.choretracker.core.test.mock.sampleChore
import cz.dcervenka.choretracker.core.test.mock.sampleHousehold
import cz.dcervenka.choretracker.core.test.mock.sampleMembers
import cz.dcervenka.choretracker.core.test.rule.TestCoroutineRule
import cz.dcervenka.choretracker.feature.chores.impl.contract.ChoreFilter
import cz.dcervenka.choretracker.feature.chores.impl.contract.ChoresUiEvent
import cz.dcervenka.choretracker.feature.chores.impl.contract.ChoresUiIntent
import cz.dcervenka.choretracker.feature.chores.impl.contract.StarterChore
import io.mockk.MockKAnnotations
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.impl.annotations.MockK
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DayOfWeek
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class ChoresViewModelTest {

    @get:Rule
    val coroutineRule = TestCoroutineRule(startPaused = true)

    @MockK
    lateinit var observeCurrentHouseholdUseCase: ObserveCurrentHouseholdUseCase

    @MockK
    lateinit var observeChoresUseCase: ObserveChoresUseCase

    @MockK
    lateinit var observeCompletedChoreIdsUseCase: ObserveCompletedChoreIdsUseCase

    @MockK
    lateinit var observeMembersUseCase: ObserveMembersUseCase

    @MockK
    lateinit var observeStaleChoresUseCase: ObserveStaleChoresUseCase

    @MockK
    lateinit var observeReminderSettingsUseCase: ObserveReminderSettingsUseCase

    @MockK
    lateinit var observeMutedReminderChoresUseCase: ObserveMutedReminderChoresUseCase

    @MockK
    lateinit var observePersonalChoresUseCase: ObservePersonalChoresUseCase

    @MockK
    lateinit var observePersonalStaleChoresUseCase: ObservePersonalStaleChoresUseCase

    @MockK
    lateinit var addPersonalChoreUseCase: AddPersonalChoreUseCase

    @MockK
    lateinit var observeAuthStateUseCase: ObserveAuthStateUseCase

    @MockK
    lateinit var addChoreUseCase: AddChoreUseCase

    @MockK
    lateinit var updateChoreNameUseCase: UpdateChoreNameUseCase

    @MockK
    lateinit var updateChoreCategoryUseCase: UpdateChoreCategoryUseCase

    @MockK
    lateinit var updateChoreScheduleUseCase: UpdateChoreScheduleUseCase

    @MockK
    lateinit var updateChoreActiveUseCase: UpdateChoreActiveUseCase

    @MockK
    lateinit var updateChoreRotationUseCase: UpdateChoreRotationUseCase

    @MockK
    lateinit var updateChoreGroupUseCase: UpdateChoreGroupUseCase

    @MockK
    lateinit var deleteChoreUseCase: DeleteChoreUseCase

    @MockK
    lateinit var logCompletionUseCase: LogCompletionUseCase

    @MockK
    lateinit var deleteCompletionUseCase: DeleteCompletionUseCase

    @MockK
    lateinit var setChoreReminderMutedUseCase: SetChoreReminderMutedUseCase

    @MockK
    lateinit var sendChoreRequestsUseCase: SendChoreRequestsUseCase

    private val householdFlow = MutableStateFlow<Household?>(null)
    private val choresFlow = MutableStateFlow(emptyList<Chore>())
    private val completedChoreIdsFlow = MutableStateFlow(emptySet<String>())
    private val membersFlow = MutableStateFlow(emptyList<HouseholdMember>())
    private val staleChoresFlow = MutableStateFlow(emptyList<ChoreStaleness>())
    private val reminderSettingsFlow = MutableStateFlow(ReminderSettings())
    private val mutedReminderChoreIdsFlow = MutableStateFlow(emptySet<String>())
    private val personalChoresFlow = MutableStateFlow(emptyList<Chore>())
    private val authStateFlow = MutableStateFlow<AuthState>(sampleAuthenticatedState())

    @Before
    fun setUp() {
        MockKAnnotations.init(this)
        householdFlow.value = null
        choresFlow.value = emptyList()
        completedChoreIdsFlow.value = emptySet()
        membersFlow.value = emptyList()
        staleChoresFlow.value = emptyList()
        reminderSettingsFlow.value = ReminderSettings()
        mutedReminderChoreIdsFlow.value = emptySet()
        every { observeCurrentHouseholdUseCase() } returns householdFlow
        every { observeChoresUseCase(any()) } answers { choresFlow }
        every { observeCompletedChoreIdsUseCase(any()) } answers { completedChoreIdsFlow }
        every { observeMembersUseCase(any()) } answers { membersFlow }
        every { observeStaleChoresUseCase() } returns staleChoresFlow
        every { observeReminderSettingsUseCase() } returns reminderSettingsFlow
        every { observeMutedReminderChoresUseCase() } returns mutedReminderChoreIdsFlow
        personalChoresFlow.value = emptyList()
        every { observePersonalChoresUseCase() } returns personalChoresFlow
        every { observePersonalStaleChoresUseCase() } returns MutableStateFlow(emptyList())
        authStateFlow.value = sampleAuthenticatedState()
        every { observeAuthStateUseCase() } returns authStateFlow
        coEvery { addPersonalChoreUseCase(any(), any(), any()) } returns AppResult.Success("personal-1")
        coEvery { addChoreUseCase(any(), any(), any(), any()) } returns AppResult.Success("chore-1")
        coEvery { updateChoreNameUseCase(any(), any()) } returns AppResult.Success(Unit)
        coEvery { updateChoreCategoryUseCase(any(), any()) } returns AppResult.Success(Unit)
        coEvery { updateChoreScheduleUseCase(any(), any()) } returns AppResult.Success(Unit)
        coEvery { updateChoreActiveUseCase(any(), any()) } returns AppResult.Success(Unit)
        coEvery { updateChoreRotationUseCase(any(), any()) } returns AppResult.Success(Unit)
        coEvery { updateChoreGroupUseCase(any(), any()) } returns AppResult.Success(Unit)
        coEvery { deleteChoreUseCase(any()) } returns AppResult.Success(Unit)
        coEvery { logCompletionUseCase(any(), any(), any(), any(), any()) } returns AppResult.Success("completion-1")
        coEvery { deleteCompletionUseCase(any()) } returns AppResult.Success(Unit)
        coEvery { setChoreReminderMutedUseCase(any(), any()) } returns Unit
        coEvery { sendChoreRequestsUseCase(any(), any(), any(), any()) } returns AppResult.Success(Unit)
    }

    @Test
    fun `ui state combines household, chores and members, dropping soft-deleted chores`() =
        runTest(coroutineRule.dispatcher) {
            val viewModel = createViewModel()

            viewModel.uiState.test {
                assertThat(awaitItem().householdId).isNull()

                householdFlow.value = sampleHousehold()
                membersFlow.value = sampleMembers()
                choresFlow.value = listOf(
                    sampleChore(),
                    sampleChore().copy(id = "chore-2", deletedAt = sampleChore().createdAt),
                )

                val state = awaitItem()
                assertThat(state.householdId).isEqualTo("household-1")
                assertThat(state.chores).hasSize(1)
                assertThat(state.chores.first().id).isEqualTo("chore-1")
                assertThat(state.members).hasSize(2)
                assertThat(state.isManager).isTrue()
            }
        }

    @Test
    fun `filter and query intents update ui state`() = runTest(coroutineRule.dispatcher) {
        householdFlow.value = sampleHousehold()
        val viewModel = createViewModel()

        viewModel.uiState.test {
            awaitItem()
            viewModel.dispatch(ChoresUiIntent.FilterChanged(ChoreFilter.OVERDUE))
            assertThat(awaitItem().filter).isEqualTo(ChoreFilter.OVERDUE)

            viewModel.dispatch(ChoresUiIntent.QueryChanged("dish"))
            assertThat(awaitItem().query).isEqualTo("dish")
        }
    }

    @Test
    fun `addChore delegates to use case and emits ChoreAdded`() = runTest(coroutineRule.dispatcher) {
        val viewModel = createViewModel()

        viewModel.events.test {
            viewModel.dispatch(
                ChoresUiIntent.AddChore(
                    householdId = "household-1",
                    name = "Vacuum",
                    category = ChoreCategory.CLEANING,
                    schedule = ChoreSchedule.EveryDays(7),
                    reminderEnabled = true,
                ),
            )
            advanceUntilIdle()

            coVerify { addChoreUseCase("household-1", "Vacuum", ChoreCategory.CLEANING, ChoreSchedule.EveryDays(7)) }
            coVerify(exactly = 0) { setChoreReminderMutedUseCase(any(), any()) }
            assertThat(awaitItem()).isEqualTo(ChoresUiEvent.ChoreAdded)
        }
    }

    @Test
    fun `starter chores are added to the household and reported together`() = runTest(coroutineRule.dispatcher) {
        val viewModel = createViewModel()

        viewModel.events.test {
            viewModel.dispatch(
                ChoresUiIntent.AddStarterChores(
                    householdId = "household-1",
                    chores = listOf(
                        StarterChore("Dishes", ChoreCategory.COOKING, ChoreSchedule.EveryDays(1)),
                        StarterChore("Vacuuming", ChoreCategory.CLEANING, ChoreSchedule.EveryDays(7)),
                    ),
                ),
            )
            advanceUntilIdle()

            coVerify { addChoreUseCase("household-1", "Dishes", ChoreCategory.COOKING, ChoreSchedule.EveryDays(1)) }
            coVerify {
                addChoreUseCase("household-1", "Vacuuming", ChoreCategory.CLEANING, ChoreSchedule.EveryDays(7))
            }
            assertThat(awaitItem()).isEqualTo(ChoresUiEvent.ChoresAdded(2))
        }
    }

    @Test
    fun `addChore for only me creates a personal chore, not a household one`() = runTest(coroutineRule.dispatcher) {
        val viewModel = createViewModel()

        viewModel.events.test {
            viewModel.dispatch(
                ChoresUiIntent.AddChore(
                    householdId = "household-1",
                    name = "Gym",
                    category = ChoreCategory.OTHER,
                    schedule = ChoreSchedule.EveryDays(2),
                    reminderEnabled = true,
                    personal = true,
                ),
            )
            advanceUntilIdle()

            coVerify { addPersonalChoreUseCase("Gym", ChoreCategory.OTHER, ChoreSchedule.EveryDays(2)) }
            coVerify(exactly = 0) { addChoreUseCase(any(), any(), any(), any()) }
            assertThat(awaitItem()).isEqualTo(ChoresUiEvent.ChoreAdded)
        }
    }

    @Test
    fun `personal chores are listed with the household's`() = runTest(coroutineRule.dispatcher) {
        householdFlow.value = sampleHousehold()
        choresFlow.value = listOf(sampleChore())
        personalChoresFlow.value = listOf(sampleChore().copy(id = "personal-1", householdId = "", isPersonal = true))
        val viewModel = createViewModel()

        viewModel.uiState.test {
            advanceUntilIdle()
            assertThat(expectMostRecentItem().chores.map { it.id }).containsExactly("chore-1", "personal-1")
        }
    }

    @Test
    fun `addChore with the reminder switched off mutes the new chore`() = runTest(coroutineRule.dispatcher) {
        val viewModel = createViewModel()

        viewModel.events.test {
            viewModel.dispatch(
                ChoresUiIntent.AddChore(
                    householdId = "household-1",
                    name = "Vacuum",
                    category = ChoreCategory.CLEANING,
                    schedule = ChoreSchedule.EveryDays(7),
                    reminderEnabled = false,
                ),
            )
            advanceUntilIdle()

            coVerify { setChoreReminderMutedUseCase("chore-1", muted = true) }
            assertThat(awaitItem()).isEqualTo(ChoresUiEvent.ChoreAdded)
        }
    }

    @Test
    fun `addChore emits an error event when the use case fails`() = runTest(coroutineRule.dispatcher) {
        coEvery { addChoreUseCase(any(), any(), any(), any()) } returns AppResult.Error(AppError.INVALID_FREQUENCY)
        val viewModel = createViewModel()

        viewModel.events.test {
            viewModel.dispatch(
                ChoresUiIntent.AddChore(
                    householdId = "household-1",
                    name = "Vacuum",
                    category = ChoreCategory.CLEANING,
                    schedule = ChoreSchedule.EveryDays(-1),
                    reminderEnabled = false,
                ),
            )
            advanceUntilIdle()

            assertThat(awaitItem()).isEqualTo(ChoresUiEvent.Error(AppError.INVALID_FREQUENCY))
            coVerify(exactly = 0) { setChoreReminderMutedUseCase(any(), any()) }
        }
    }

    @Test
    fun `updateChore only calls the use case for fields that actually changed`() = runTest(coroutineRule.dispatcher) {
        householdFlow.value = sampleHousehold()
        choresFlow.value = listOf(sampleChore())
        val viewModel = createViewModel()
        val stateJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.dispatch(
            ChoresUiIntent.UpdateChore(
                choreId = "chore-1",
                name = "Kitchen deep clean",
                category = sampleChore().category,
                schedule = sampleChore().schedule,
                isActive = sampleChore().isActive,
            ),
        )
        advanceUntilIdle()

        coVerify { updateChoreNameUseCase("chore-1", "Kitchen deep clean") }
        coVerify(exactly = 0) { updateChoreCategoryUseCase(any(), any()) }
        coVerify(exactly = 0) { updateChoreScheduleUseCase(any(), any()) }
        coVerify(exactly = 0) { updateChoreActiveUseCase(any(), any()) }
        coVerify(exactly = 0) { updateChoreRotationUseCase(any(), any()) }
        coVerify(exactly = 0) { updateChoreGroupUseCase(any(), any()) }
        stateJob.cancel()
    }

    @Test
    fun `updateChore moves the chore to another group or out of it`() = runTest(coroutineRule.dispatcher) {
        householdFlow.value = sampleHousehold()
        choresFlow.value = listOf(sampleChore().copy(groupName = "Trash"))
        val viewModel = createViewModel()
        val stateJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        fun update(groupName: String?) = viewModel.dispatch(
            ChoresUiIntent.UpdateChore(
                choreId = "chore-1",
                name = sampleChore().name,
                category = sampleChore().category,
                schedule = sampleChore().schedule,
                isActive = sampleChore().isActive,
                groupName = groupName,
            ),
        )

        update("Trash")
        advanceUntilIdle()
        coVerify(exactly = 0) { updateChoreGroupUseCase(any(), any()) }

        update("Recycling")
        advanceUntilIdle()
        coVerify { updateChoreGroupUseCase("chore-1", "Recycling") }

        update(null)
        advanceUntilIdle()
        coVerify { updateChoreGroupUseCase("chore-1", null) }
        stateJob.cancel()
    }

    @Test
    fun `updateChore restarts the rotation only when its members change`() = runTest(coroutineRule.dispatcher) {
        householdFlow.value = sampleHousehold()
        choresFlow.value = listOf(sampleChore().copy(rotationMemberIds = listOf("member-1", "member-2")))
        val viewModel = createViewModel()
        val stateJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        fun update(rotation: List<String>) = viewModel.dispatch(
            ChoresUiIntent.UpdateChore(
                choreId = "chore-1",
                name = sampleChore().name,
                category = sampleChore().category,
                schedule = sampleChore().schedule,
                isActive = sampleChore().isActive,
                rotationMemberIds = rotation,
            ),
        )

        update(listOf("member-2", "member-1"))
        advanceUntilIdle()
        coVerify(exactly = 0) { updateChoreRotationUseCase(any(), any()) }

        update(listOf("member-1", "member-2", "member-3"))
        advanceUntilIdle()
        coVerify { updateChoreRotationUseCase("chore-1", listOf("member-1", "member-2", "member-3")) }
        stateJob.cancel()
    }

    @Test
    fun `updateChore saves a schedule change that keeps frequencyDays`() = runTest(coroutineRule.dispatcher) {
        householdFlow.value = sampleHousehold()
        // Tuesdays store frequencyDays = 7 for older versions, the same as the Weekly preset.
        val tuesdays = ChoreSchedule.Weekdays(setOf(DayOfWeek.TUESDAY))
        choresFlow.value = listOf(sampleChore().copy(frequencyDays = 7, scheduleWeekdays = tuesdays.days))
        val viewModel = createViewModel()
        val stateJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        fun update(schedule: ChoreSchedule?) = viewModel.dispatch(
            ChoresUiIntent.UpdateChore(
                choreId = "chore-1",
                name = sampleChore().name,
                category = sampleChore().category,
                schedule = schedule,
                isActive = sampleChore().isActive,
            ),
        )

        update(tuesdays)
        advanceUntilIdle()
        coVerify(exactly = 0) { updateChoreScheduleUseCase(any(), any()) }

        update(ChoreSchedule.EveryDays(7))
        update(ChoreSchedule.MonthDay(1))
        update(null)
        advanceUntilIdle()
        coVerify { updateChoreScheduleUseCase("chore-1", ChoreSchedule.EveryDays(7)) }
        coVerify { updateChoreScheduleUseCase("chore-1", ChoreSchedule.MonthDay(1)) }
        coVerify { updateChoreScheduleUseCase("chore-1", null) }
        stateJob.cancel()
    }

    @Test
    fun `deleteChore delegates to use case, unmutes the chore and emits ChoreDeleted`() =
        runTest(coroutineRule.dispatcher) {
            val viewModel = createViewModel()

            viewModel.events.test {
                viewModel.dispatch(ChoresUiIntent.DeleteChore("chore-1"))
                advanceUntilIdle()

                coVerify { deleteChoreUseCase("chore-1") }
                coVerify { setChoreReminderMutedUseCase("chore-1", muted = false) }
                assertThat(awaitItem()).isEqualTo(ChoresUiEvent.ChoreDeleted)
            }
        }

    @Test
    fun `deleteChore keeps the reminder state when the delete fails`() = runTest(coroutineRule.dispatcher) {
        coEvery { deleteChoreUseCase(any()) } returns AppResult.Error(AppError.UNKNOWN)
        val viewModel = createViewModel()

        viewModel.events.test {
            viewModel.dispatch(ChoresUiIntent.DeleteChore("chore-1"))
            advanceUntilIdle()

            assertThat(awaitItem()).isEqualTo(ChoresUiEvent.Error(AppError.UNKNOWN))
            coVerify(exactly = 0) { setChoreReminderMutedUseCase(any(), any()) }
        }
    }

    @Test
    fun `logCompletion success emits an undo event with the chore name`() = runTest(coroutineRule.dispatcher) {
        householdFlow.value = sampleHousehold()
        choresFlow.value = listOf(sampleChore())
        val viewModel = createViewModel()
        val stateJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.undoEvents.test {
            viewModel.dispatch(
                ChoresUiIntent.LogCompletion(
                    householdId = "household-1",
                    choreId = "chore-1",
                    participantIds = listOf("member-1"),
                    note = null,
                    completedAt = null,
                ),
            )
            advanceUntilIdle()

            assertThat(awaitItem()).isEqualTo(UndoEvent("completion-1", "Kitchen"))
        }
        stateJob.cancel()
    }

    @Test
    fun `deleteCompletion emits an error event when the use case fails`() = runTest(coroutineRule.dispatcher) {
        coEvery { deleteCompletionUseCase(any()) } returns AppResult.Error(AppError.COMPLETION_DELETE_FORBIDDEN)
        val viewModel = createViewModel()

        viewModel.events.test {
            viewModel.dispatch(ChoresUiIntent.DeleteCompletion("completion-1"))
            advanceUntilIdle()

            assertThat(awaitItem()).isEqualTo(ChoresUiEvent.Error(AppError.COMPLETION_DELETE_FORBIDDEN))
        }
    }

    @Test
    fun `ui state exposes whether reminders are on and which chores are muted`() = runTest(coroutineRule.dispatcher) {
        householdFlow.value = sampleHousehold()
        reminderSettingsFlow.value = ReminderSettings(enabled = true)
        mutedReminderChoreIdsFlow.value = setOf("chore-1")
        val viewModel = createViewModel()

        viewModel.uiState.test {
            awaitItem()
            val state = awaitItem()
            assertThat(state.remindersEnabled).isTrue()
            assertThat(state.mutedReminderChoreIds).containsExactly("chore-1")
        }
    }

    @Test
    fun `ui state marks preview mode, which can't keep personal chores`() = runTest(coroutineRule.dispatcher) {
        householdFlow.value = sampleHousehold()
        authStateFlow.value = AuthState.Authenticated(
            AppUser(id = "preview-user", email = null, displayName = "Preview User", isPreview = true),
        )
        val viewModel = createViewModel()

        viewModel.uiState.test {
            advanceUntilIdle()
            assertThat(expectMostRecentItem().isPreview).isTrue()
        }
    }

    @Test
    fun `sendRequests asks the chosen member and confirms with their name`() = runTest(coroutineRule.dispatcher) {
        val viewModel = createViewModel()
        val events = mutableListOf<ChoresUiEvent>()
        val eventsJob = launch { viewModel.events.collect { events += it } }

        viewModel.dispatch(ChoresUiIntent.SendRequests("household-1", sampleMembers()[1], listOf("chore-1"), "Tonight"))
        advanceUntilIdle()

        coVerify { sendChoreRequestsUseCase("household-1", "member-2", listOf("chore-1"), "Tonight") }
        assertThat(events).containsExactly(ChoresUiEvent.RequestsSent("Alex"))
        eventsJob.cancel()
    }

    @Test
    fun `setChoreReminder mutes a chore when turned off and unmutes it when turned on`() =
        runTest(coroutineRule.dispatcher) {
            val viewModel = createViewModel()

            viewModel.dispatch(ChoresUiIntent.SetChoreReminder("chore-1", enabled = false))
            advanceUntilIdle()
            coVerify { setChoreReminderMutedUseCase("chore-1", muted = true) }

            viewModel.dispatch(ChoresUiIntent.SetChoreReminder("chore-1", enabled = true))
            advanceUntilIdle()
            coVerify { setChoreReminderMutedUseCase("chore-1", muted = false) }
        }
}

private fun ChoresViewModelTest.createViewModel() = ChoresViewModel(
    observeCurrentHouseholdUseCase,
    observeChoresUseCase,
    observeCompletedChoreIdsUseCase,
    observeMembersUseCase,
    observeStaleChoresUseCase,
    observeReminderSettingsUseCase,
    observeMutedReminderChoresUseCase,
    observePersonalChoresUseCase,
    observePersonalStaleChoresUseCase,
    observeAuthStateUseCase,
    addChoreUseCase,
    addPersonalChoreUseCase,
    updateChoreNameUseCase,
    updateChoreCategoryUseCase,
    updateChoreScheduleUseCase,
    updateChoreActiveUseCase,
    updateChoreRotationUseCase,
    updateChoreGroupUseCase,
    deleteChoreUseCase,
    logCompletionUseCase,
    deleteCompletionUseCase,
    setChoreReminderMutedUseCase,
    sendChoreRequestsUseCase,
)
