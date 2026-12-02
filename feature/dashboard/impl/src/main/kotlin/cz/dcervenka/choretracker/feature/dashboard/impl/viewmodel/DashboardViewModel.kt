package cz.dcervenka.choretracker.feature.dashboard.impl.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cz.dcervenka.choretracker.core.common.AppResult
import cz.dcervenka.choretracker.core.common.EmptyResult
import cz.dcervenka.choretracker.core.domain.usecase.CancelChoreRequestUseCase
import cz.dcervenka.choretracker.core.domain.usecase.DeclineChoreRequestUseCase
import cz.dcervenka.choretracker.core.domain.usecase.DeleteCompletionUseCase
import cz.dcervenka.choretracker.core.domain.usecase.DismissGettingStartedUseCase
import cz.dcervenka.choretracker.core.domain.usecase.DismissNotificationsBannerUseCase
import cz.dcervenka.choretracker.core.domain.usecase.LogCompletionUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveAuthStateUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveChoreRequestsUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveCurrentDashboardUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveCurrentHouseholdUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveGettingStartedDismissedUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveInviteNotificationsEnabledUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveMembersUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveNotificationsBannerDismissedUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveRecentCompletionsUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveReminderSettingsUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveRequestNotificationsEnabledUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveSyncStateUseCase
import cz.dcervenka.choretracker.core.domain.usecase.RefreshHouseholdUseCase
import cz.dcervenka.choretracker.core.domain.usecase.RetryPendingSyncUseCase
import cz.dcervenka.choretracker.core.domain.usecase.SendChoreRequestsUseCase
import cz.dcervenka.choretracker.core.domain.usecase.UpdateCompletionUseCase
import cz.dcervenka.choretracker.core.model.auth.AuthState
import cz.dcervenka.choretracker.core.model.chore.ChoreRequests
import cz.dcervenka.choretracker.core.model.error.AppError
import cz.dcervenka.choretracker.core.model.stats.RecentCompletion
import cz.dcervenka.choretracker.feature.dashboard.impl.contract.DashboardUiIntent
import cz.dcervenka.choretracker.feature.dashboard.impl.contract.DashboardUiState
import cz.dcervenka.choretracker.feature.dashboard.impl.contract.GettingStarted
import cz.dcervenka.choretracker.feature.dashboard.impl.contract.Nudge
import cz.dcervenka.choretracker.feature.dashboard.impl.contract.SyncStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.time.Instant

@HiltViewModel
class DashboardViewModel @Inject constructor(
    observeCurrentDashboardUseCase: ObserveCurrentDashboardUseCase,
    observeCurrentHouseholdUseCase: ObserveCurrentHouseholdUseCase,
    observeMembersUseCase: ObserveMembersUseCase,
    observeRecentCompletionsUseCase: ObserveRecentCompletionsUseCase,
    observeSyncStateUseCase: ObserveSyncStateUseCase,
    observeNotificationsBannerDismissedUseCase: ObserveNotificationsBannerDismissedUseCase,
    observeReminderSettingsUseCase: ObserveReminderSettingsUseCase,
    observeInviteNotificationsEnabledUseCase: ObserveInviteNotificationsEnabledUseCase,
    observeRequestNotificationsEnabledUseCase: ObserveRequestNotificationsEnabledUseCase,
    observeAuthStateUseCase: ObserveAuthStateUseCase,
    observeChoreRequestsUseCase: ObserveChoreRequestsUseCase,
    observeGettingStartedDismissedUseCase: ObserveGettingStartedDismissedUseCase,
    private val logCompletionUseCase: LogCompletionUseCase,
    private val updateCompletionUseCase: UpdateCompletionUseCase,
    private val deleteCompletionUseCase: DeleteCompletionUseCase,
    private val retryPendingSyncUseCase: RetryPendingSyncUseCase,
    private val refreshHouseholdUseCase: RefreshHouseholdUseCase,
    private val dismissNotificationsBannerUseCase: DismissNotificationsBannerUseCase,
    private val declineChoreRequestUseCase: DeclineChoreRequestUseCase,
    private val cancelChoreRequestUseCase: CancelChoreRequestUseCase,
    private val sendChoreRequestsUseCase: SendChoreRequestsUseCase,
    private val dismissGettingStartedUseCase: DismissGettingStartedUseCase,
) : ViewModel() {

    private val _undoChannel = Channel<UndoEvent>(Channel.BUFFERED)
    val undoEvents: Flow<UndoEvent> = _undoChannel.receiveAsFlow()

    private val _errorChannel = Channel<AppError>(Channel.BUFFERED)
    val errorEvents: Flow<AppError> = _errorChannel.receiveAsFlow()

    private val isRefreshing = MutableStateFlow(false)

    // Null until the screen reports it, so the banner stays hidden rather than guessing.
    private val systemNotificationsEnabled = MutableStateFlow<Boolean?>(null)

    // Starts hidden instead of waiting for these reads, so the dashboard itself never waits on them.
    private val notificationsBanner: Flow<NotificationsBannerInputs> = combine(
        systemNotificationsEnabled,
        observeNotificationsBannerDismissedUseCase(),
        observeReminderSettingsUseCase(),
        combine(observeInviteNotificationsEnabledUseCase(), observeRequestNotificationsEnabledUseCase(), ::Pair),
        observeAuthStateUseCase(),
    ) { systemEnabled, dismissed, reminderSettings, (inviteNotificationsEnabled, requestNotificationsEnabled), authState ->
        NotificationsBannerInputs(
            blocked = systemEnabled == false &&
                !dismissed &&
                (authState as? AuthState.Authenticated)?.user?.isPreview != true,
            remindersEnabled = reminderSettings.enabled,
            inviteNotificationsEnabled = inviteNotificationsEnabled,
            requestNotificationsEnabled = requestNotificationsEnabled,
        )
    }.onStart { emit(NotificationsBannerInputs()) }

    // Assumed online until the screen reports otherwise, so the indicator doesn't open on "Offline".
    private val networkAvailable = MutableStateFlow(true)

    private val syncsRemotely: Flow<Boolean> = observeAuthStateUseCase()
        .map { (it as? AuthState.Authenticated)?.user?.isPreview == false }
        .onStart { emit(false) }

    val uiState: StateFlow<DashboardUiState> = observeCurrentHouseholdUseCase()
        .filterNotNull()
        .flatMapLatest { household ->
            combine(
                observeCurrentDashboardUseCase(),
                observeMembersUseCase(household.id),
                observeRecentCompletionsUseCase(household.id, limit = 25),
                observeSyncStateUseCase(household.id),
                isRefreshing,
            ) { snapshot, members, completions, syncState, refreshing ->
                val currentMember = members.find { it.isCurrentUser }
                DashboardUiState(
                    snapshot = snapshot,
                    members = members,
                    isManager = currentMember?.role?.isManager == true,
                    currentUserId = currentMember?.userId,
                    allCompletions = completions,
                    syncState = syncState,
                    isRefreshing = refreshing,
                )
            }.combine(observeChoreRequestsUseCase(household.id)) { state, requests ->
                state.copy(requests = requests, nudges = nudges(state, requests))
            }
        }
        .combine(notificationsBanner) { state, banner ->
            // Only for notifications this user would actually get: invite-accepted pushes go to whoever
            // sent the invite, and only the owner and admins can. Requests come from any other linked member.
            val canBeAsked = state.members.any { !it.isCurrentUser && it.userId != null && it.removedAt == null }
            state.copy(
                showNotificationsBanner = banner.blocked &&
                    (
                        banner.remindersEnabled ||
                            (banner.inviteNotificationsEnabled && state.isManager) ||
                            (banner.requestNotificationsEnabled && canBeAsked)
                        ),
            )
        }
        .combine(observeGettingStartedDismissedUseCase()) { state, dismissed ->
            state.copy(gettingStarted = if (dismissed) null else gettingStarted(state))
        }
        .combine(combine(networkAvailable, syncsRemotely, ::Pair)) { state, (online, syncsRemotely) ->
            val syncState = state.syncState
            state.copy(
                syncStatus = when {
                    !syncsRemotely -> null
                    // Offline uploads fail too; that's expected, so it isn't reported as a sync problem.
                    !online -> SyncStatus.OFFLINE
                    syncState != null && (syncState.pendingOperations > 0 || syncState.lastError != null) ->
                        SyncStatus.NOT_SYNCED
                    else -> SyncStatus.SYNCED
                },
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = DashboardUiState(),
        )

    // uiState.allCompletions is capped at 25 for the dashboard's own 3-item preview - the
    // dedicated "see all" screen and the completion-detail lookup both need the full history
    // instead, so they observe this separately rather than sharing that capped list. Null (not
    // emptyList()) means "hasn't loaded yet", same convention as DashboardUiState.snapshot - a
    // household that genuinely has zero completions must not be mistaken for still-loading.
    val completionHistory: StateFlow<List<RecentCompletion>?> = observeCurrentHouseholdUseCase()
        .filterNotNull()
        .flatMapLatest { household -> observeRecentCompletionsUseCase(household.id, limit = Int.MAX_VALUE) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )

    fun dispatch(intent: DashboardUiIntent) {
        when (intent) {
            is DashboardUiIntent.LogCompletion -> logCompletion(
                householdId = intent.householdId,
                choreId = intent.choreId,
                participantIds = intent.participantIds,
                note = intent.note,
                completedAt = intent.completedAt,
            )
            is DashboardUiIntent.UpdateCompletion -> updateCompletion(
                intent.completionId,
                intent.note,
                intent.participantIds,
            )
            is DashboardUiIntent.DeleteCompletion -> deleteCompletion(intent.completionId)
            DashboardUiIntent.RetrySync -> retrySync()
            DashboardUiIntent.Refresh -> refresh()
            DashboardUiIntent.DismissNotificationsBanner -> viewModelScope.launch { dismissNotificationsBannerUseCase() }
            DashboardUiIntent.DismissGettingStarted -> viewModelScope.launch { dismissGettingStartedUseCase() }
            is DashboardUiIntent.SystemNotificationsChanged -> systemNotificationsEnabled.value = intent.enabled
            is DashboardUiIntent.NetworkAvailabilityChanged -> networkAvailable.value = intent.available
            is DashboardUiIntent.DeclineRequest -> resolveRequest { declineChoreRequestUseCase(intent.requestId) }
            is DashboardUiIntent.CancelRequest -> resolveRequest { cancelChoreRequestUseCase(intent.requestId) }
            is DashboardUiIntent.Remind -> remind(intent.choreId)
        }
    }

    private fun remind(choreId: String) {
        val state = uiState.value
        val household = state.snapshot?.household ?: return
        val nudge = state.nudges[choreId]?.takeUnless { it.alreadyAsked } ?: return
        resolveRequest { sendChoreRequestsUseCase(household.id, nudge.memberId, listOf(choreId), null) }
    }

    private fun resolveRequest(action: suspend () -> EmptyResult) {
        viewModelScope.launch {
            val result = action()
            if (result is AppResult.Error) _errorChannel.send(result.error)
        }
    }

    private fun logCompletion(
        householdId: String,
        choreId: String,
        participantIds: List<String>,
        note: String?,
        completedAt: Instant? = null,
    ) {
        viewModelScope.launch {
            val result = logCompletionUseCase(
                householdId = householdId,
                choreId = choreId,
                participantMemberIds = participantIds,
                note = note,
                completedAt = completedAt,
            )
            when (result) {
                is AppResult.Success -> {
                    val choreName = uiState.value.snapshot?.activeChores
                        ?.find { it.id == choreId }?.name.orEmpty()
                    _undoChannel.send(UndoEvent(result.value, choreName))
                }
                is AppResult.Error -> _errorChannel.send(result.error)
            }
        }
    }

    private fun updateCompletion(completionId: String, note: String?, participantIds: List<String>) {
        viewModelScope.launch {
            val result = updateCompletionUseCase(completionId, note, participantIds)
            if (result is AppResult.Error) {
                _errorChannel.send(result.error)
            }
        }
    }

    private fun deleteCompletion(completionId: String) {
        viewModelScope.launch {
            val result = deleteCompletionUseCase(completionId)
            if (result is AppResult.Error) {
                _errorChannel.send(result.error)
            }
        }
    }

    private fun retrySync() {
        viewModelScope.launch {
            val result = retryPendingSyncUseCase()
            if (result is AppResult.Error) {
                _errorChannel.send(result.error)
            }
        }
    }

    private fun refresh() {
        viewModelScope.launch {
            isRefreshing.value = true
            refreshHouseholdUseCase()
            isRefreshing.value = false
        }
    }

    private data class NotificationsBannerInputs(
        val blocked: Boolean = false,
        val remindersEnabled: Boolean = false,
        val inviteNotificationsEnabled: Boolean = false,
        val requestNotificationsEnabled: Boolean = false,
    )
}

// Personal chores and logs don't count: the steps are about the household's shared list.
private fun gettingStarted(state: DashboardUiState): GettingStarted? {
    val snapshot = state.snapshot ?: return null
    val steps = GettingStarted(
        hasChores = snapshot.activeChores.any { !it.isPersonal },
        hasOtherMembers = state.members.count { it.removedAt == null } > 1,
        hasLogged = state.allCompletions.isNotEmpty(),
    )
    return steps.takeUnless { it.hasChores && it.hasOtherMembers && it.hasLogged }
}

// Only for a due chore whose turn belongs to another member who can be asked (still in the household,
// with an account). Asked already means an open request for that chore to that member.
private fun nudges(state: DashboardUiState, requests: ChoreRequests): Map<String, Nudge> =
    state.snapshot?.staleChores.orEmpty().mapNotNull { stale ->
        val turn = stale.turn?.takeUnless { it.isCurrentUser }
        val member = turn?.let { state.members.find { it.id == turn.memberId } }
            ?.takeIf { it.userId != null && it.removedAt == null }
        member?.let {
            stale.choreId to Nudge(
                memberId = member.id,
                memberName = member.displayName,
                alreadyAsked = requests.waitingOn.any {
                    it.choreId == stale.choreId && it.otherMemberId == member.id && !it.declined
                },
            )
        }
    }.toMap()
