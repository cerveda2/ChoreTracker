package cz.dcervenka.choretracker.feature.chores.impl.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import cz.dcervenka.choretracker.core.model.auth.AuthState
import cz.dcervenka.choretracker.core.model.chore.Chore
import cz.dcervenka.choretracker.core.model.household.HouseholdMember
import cz.dcervenka.choretracker.core.model.household.HouseholdRole
import cz.dcervenka.choretracker.core.model.stats.ChoreStaleness
import cz.dcervenka.choretracker.feature.chores.impl.contract.ChoreFilter
import cz.dcervenka.choretracker.feature.chores.impl.contract.ChoresUiEvent
import cz.dcervenka.choretracker.feature.chores.impl.contract.ChoresUiIntent
import cz.dcervenka.choretracker.feature.chores.impl.contract.ChoresUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@Suppress("TooManyFunctions")
@HiltViewModel
class ChoresViewModel @Inject constructor(
    observeCurrentHouseholdUseCase: ObserveCurrentHouseholdUseCase,
    observeChoresUseCase: ObserveChoresUseCase,
    observeCompletedChoreIdsUseCase: ObserveCompletedChoreIdsUseCase,
    observeMembersUseCase: ObserveMembersUseCase,
    observeStaleChoresUseCase: ObserveStaleChoresUseCase,
    observeReminderSettingsUseCase: ObserveReminderSettingsUseCase,
    observeMutedReminderChoresUseCase: ObserveMutedReminderChoresUseCase,
    observePersonalChoresUseCase: ObservePersonalChoresUseCase,
    observePersonalStaleChoresUseCase: ObservePersonalStaleChoresUseCase,
    observeAuthStateUseCase: ObserveAuthStateUseCase,
    private val addChoreUseCase: AddChoreUseCase,
    private val addPersonalChoreUseCase: AddPersonalChoreUseCase,
    private val updateChoreNameUseCase: UpdateChoreNameUseCase,
    private val updateChoreCategoryUseCase: UpdateChoreCategoryUseCase,
    private val updateChoreScheduleUseCase: UpdateChoreScheduleUseCase,
    private val updateChoreActiveUseCase: UpdateChoreActiveUseCase,
    private val updateChoreRotationUseCase: UpdateChoreRotationUseCase,
    private val updateChoreGroupUseCase: UpdateChoreGroupUseCase,
    private val deleteChoreUseCase: DeleteChoreUseCase,
    private val logCompletionUseCase: LogCompletionUseCase,
    private val deleteCompletionUseCase: DeleteCompletionUseCase,
    private val setChoreReminderMutedUseCase: SetChoreReminderMutedUseCase,
    private val sendChoreRequestsUseCase: SendChoreRequestsUseCase,
) : ViewModel() {

    private val _events = Channel<ChoresUiEvent>(Channel.BUFFERED)
    val events: Flow<ChoresUiEvent> = _events.receiveAsFlow()

    private val _undoChannel = Channel<UndoEvent>(Channel.BUFFERED)
    val undoEvents: Flow<UndoEvent> = _undoChannel.receiveAsFlow()

    private val filter = MutableStateFlow(ChoreFilter.ALL)
    private val query = MutableStateFlow("")

    // Chores/members/staleness only - filter and query are cheap, UI-only fields that shouldn't
    // force a re-fetch/re-filter of this data on every keystroke, so they're combined in
    // downstream of it instead of inside the same combine.
    val uiState: StateFlow<ChoresUiState> = observeCurrentHouseholdUseCase()
        .filterNotNull()
        .flatMapLatest { household ->
            combine(
                combine(
                    observeChoresUseCase(household.id),
                    observePersonalChoresUseCase(),
                    observeCompletedChoreIdsUseCase(household.id),
                ) { chores, personalChores, completedChoreIds -> (chores + personalChores) to completedChoreIds },
                observeMembersUseCase(household.id),
                combine(observeStaleChoresUseCase(), observePersonalStaleChoresUseCase()) { household, personal ->
                    household + personal
                },
                combine(
                    observeReminderSettingsUseCase().map { it.enabled }.distinctUntilChanged(),
                    observeAuthStateUseCase()
                        .map { (it as? AuthState.Authenticated)?.user?.isPreview == true }
                        .distinctUntilChanged(),
                    ::Pair,
                ),
                observeMutedReminderChoresUseCase().distinctUntilChanged(),
            ) { (chores, completedChoreIds), members, staleChores, (remindersEnabled, isPreview), mutedReminderChoreIds ->
                ChoresBaseData(
                    householdId = household.id,
                    chores = chores.filter { it.deletedAt == null },
                    staleness = staleChores.associateBy { it.choreId },
                    members = members,
                    isManager = members.any {
                        it.isCurrentUser && (it.role == HouseholdRole.OWNER || it.role == HouseholdRole.ADMIN)
                    },
                    currentUserId = members.find { it.isCurrentUser }?.userId,
                    completedChoreIds = completedChoreIds,
                    remindersEnabled = remindersEnabled,
                    mutedReminderChoreIds = mutedReminderChoreIds,
                    isPreview = isPreview,
                )
            }
        }
        .combine(filter) { base, currentFilter -> base to currentFilter }
        .combine(query) { (base, currentFilter), currentQuery ->
            ChoresUiState(
                householdId = base.householdId,
                chores = base.chores,
                staleness = base.staleness,
                members = base.members,
                isManager = base.isManager,
                currentUserId = base.currentUserId,
                completedChoreIds = base.completedChoreIds,
                remindersEnabled = base.remindersEnabled,
                mutedReminderChoreIds = base.mutedReminderChoreIds,
                isPreview = base.isPreview,
                filter = currentFilter,
                query = currentQuery,
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ChoresUiState(),
        )

    fun dispatch(intent: ChoresUiIntent) {
        when (intent) {
            is ChoresUiIntent.FilterChanged -> filter.value = intent.filter
            is ChoresUiIntent.QueryChanged -> query.value = intent.value
            is ChoresUiIntent.AddChore -> addChore(intent)
            is ChoresUiIntent.AddStarterChores -> addStarterChores(intent)
            is ChoresUiIntent.UpdateChore -> updateChore(intent)
            is ChoresUiIntent.DeleteChore -> deleteChore(intent.choreId)
            is ChoresUiIntent.LogCompletion -> logCompletion(intent)
            is ChoresUiIntent.DeleteCompletion -> deleteCompletion(intent.completionId)
            is ChoresUiIntent.SetChoreReminder -> setChoreReminder(intent.choreId, intent.enabled)
            is ChoresUiIntent.SendRequests -> sendRequests(intent)
        }
    }

    private fun sendRequests(intent: ChoresUiIntent.SendRequests) {
        viewModelScope.launch {
            val result = sendChoreRequestsUseCase(intent.householdId, intent.toMember.id, intent.choreIds, intent.note)
            _events.send(
                when (result) {
                    is AppResult.Success -> ChoresUiEvent.RequestsSent(intent.toMember.displayName)
                    is AppResult.Error -> ChoresUiEvent.Error(result.error)
                },
            )
        }
    }

    private fun setChoreReminder(choreId: String, enabled: Boolean) {
        viewModelScope.launch { setChoreReminderMutedUseCase(choreId, muted = !enabled) }
    }

    private fun addChore(intent: ChoresUiIntent.AddChore) {
        viewModelScope.launch {
            val result = if (intent.personal) {
                addPersonalChoreUseCase(name = intent.name, category = intent.category, schedule = intent.schedule)
            } else {
                addChoreUseCase(
                    householdId = intent.householdId,
                    name = intent.name,
                    category = intent.category,
                    schedule = intent.schedule,
                    rotationMemberIds = intent.rotationMemberIds,
                    groupName = intent.groupName,
                )
            }
            if (result is AppResult.Success) {
                // The chore is already saved - don't let leaving the screen skip its mute.
                if (!intent.reminderEnabled) {
                    withContext(NonCancellable) { setChoreReminderMutedUseCase(result.value, muted = true) }
                }
                _events.send(ChoresUiEvent.ChoreAdded)
            } else if (result is AppResult.Error) {
                _events.send(ChoresUiEvent.Error(result.error))
            }
        }
    }

    private fun addStarterChores(intent: ChoresUiIntent.AddStarterChores) {
        viewModelScope.launch {
            val results = intent.chores.map { chore ->
                addChoreUseCase(
                    householdId = intent.householdId,
                    name = chore.name,
                    category = chore.category,
                    schedule = chore.schedule,
                )
            }
            val failure = results.filterIsInstance<AppResult.Error>().firstOrNull()
            _events.send(
                if (failure != null) {
                    ChoresUiEvent.Error(failure.error)
                } else {
                    ChoresUiEvent.ChoresAdded(results.size)
                },
            )
        }
    }

    // The chore fields have independent use cases (each maps to its own Firestore/Room
    // write), so a single editor save fans out into one call per field - only for the fields that
    // actually changed - and reports one failure if any of them fails.
    private fun updateChore(intent: ChoresUiIntent.UpdateChore) {
        val current = uiState.value.chores.find { it.id == intent.choreId } ?: return
        viewModelScope.launch {
            val results = buildList {
                if (current.name != intent.name) {
                    add(updateChoreNameUseCase(intent.choreId, intent.name))
                }
                if (current.category != intent.category) {
                    add(updateChoreCategoryUseCase(intent.choreId, intent.category))
                }
                if (current.schedule != intent.schedule) {
                    add(updateChoreScheduleUseCase(intent.choreId, intent.schedule))
                }
                if (current.isActive != intent.isActive) {
                    add(updateChoreActiveUseCase(intent.choreId, intent.isActive))
                }
                // Compared as sets: reordering alone shouldn't restart whose-turn counting.
                if (current.rotationMemberIds.toSet() != intent.rotationMemberIds.toSet()) {
                    add(updateChoreRotationUseCase(intent.choreId, intent.rotationMemberIds))
                }
                if (current.groupName != intent.groupName) {
                    add(updateChoreGroupUseCase(intent.choreId, intent.groupName))
                }
            }
            val failure = results.filterIsInstance<AppResult.Error>().firstOrNull()
            if (failure != null) {
                _events.send(ChoresUiEvent.Error(failure.error))
            } else {
                _events.send(ChoresUiEvent.ChoreSaved)
            }
        }
    }

    private fun deleteChore(choreId: String) {
        viewModelScope.launch {
            val result = deleteChoreUseCase(choreId)
            if (result is AppResult.Success) {
                setChoreReminderMutedUseCase(choreId, muted = false)
                _events.send(ChoresUiEvent.ChoreDeleted)
            } else if (result is AppResult.Error) {
                _events.send(ChoresUiEvent.Error(result.error))
            }
        }
    }

    private fun logCompletion(intent: ChoresUiIntent.LogCompletion) {
        viewModelScope.launch {
            val result = logCompletionUseCase(
                householdId = intent.householdId,
                choreId = intent.choreId,
                participantMemberIds = intent.participantIds,
                note = intent.note,
                completedAt = intent.completedAt,
            )
            when (result) {
                is AppResult.Success -> {
                    val choreName = uiState.value.chores.find { it.id == intent.choreId }?.name.orEmpty()
                    _undoChannel.send(UndoEvent(result.value, choreName))
                }
                is AppResult.Error -> _events.send(ChoresUiEvent.Error(result.error))
            }
        }
    }

    private fun deleteCompletion(completionId: String) {
        viewModelScope.launch {
            val result = deleteCompletionUseCase(completionId)
            if (result is AppResult.Error) {
                _events.send(ChoresUiEvent.Error(result.error))
            }
        }
    }

    private data class ChoresBaseData(
        val householdId: String,
        val chores: List<Chore>,
        val staleness: Map<String, ChoreStaleness>,
        val members: List<HouseholdMember>,
        val isManager: Boolean,
        val currentUserId: String?,
        val completedChoreIds: Set<String>,
        val remindersEnabled: Boolean,
        val mutedReminderChoreIds: Set<String>,
        val isPreview: Boolean,
    )
}
