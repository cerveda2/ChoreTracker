package cz.dcervenka.choretracker.feature.settings.impl.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cz.dcervenka.choretracker.core.common.AppResult
import cz.dcervenka.choretracker.core.domain.usecase.AddMemberUseCase
import cz.dcervenka.choretracker.core.domain.usecase.CreateInviteUseCase
import cz.dcervenka.choretracker.core.domain.usecase.CreateMemberInviteUseCase
import cz.dcervenka.choretracker.core.domain.usecase.DeleteAccountUseCase
import cz.dcervenka.choretracker.core.domain.usecase.DeleteHouseholdUseCase
import cz.dcervenka.choretracker.core.domain.usecase.LeaveHouseholdUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveAllMembersUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveAuthStateUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveCurrentHouseholdUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveInvitesUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveMembersUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveReminderSettingsUseCase
import cz.dcervenka.choretracker.core.domain.usecase.ObserveThemeSettingsUseCase
import cz.dcervenka.choretracker.core.domain.usecase.RemoveMemberUseCase
import cz.dcervenka.choretracker.core.domain.usecase.SetDynamicColorUseCase
import cz.dcervenka.choretracker.core.domain.usecase.SetMemberRoleUseCase
import cz.dcervenka.choretracker.core.domain.usecase.SetThemeModeUseCase
import cz.dcervenka.choretracker.core.domain.usecase.SignOutUseCase
import cz.dcervenka.choretracker.core.domain.usecase.TransferOwnershipUseCase
import cz.dcervenka.choretracker.core.domain.usecase.UpdateCurrentMemberDisplayNameUseCase
import cz.dcervenka.choretracker.core.domain.usecase.UpdateDisplayNameUseCase
import cz.dcervenka.choretracker.core.domain.usecase.UpdateHouseholdNameUseCase
import cz.dcervenka.choretracker.core.model.auth.AuthState
import cz.dcervenka.choretracker.feature.settings.impl.contract.SettingsUiEvent
import cz.dcervenka.choretracker.feature.settings.impl.contract.SettingsUiIntent
import cz.dcervenka.choretracker.feature.settings.impl.contract.SettingsUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
@Suppress("TooManyFunctions")
class SettingsViewModel @Inject constructor(
    observeAuthStateUseCase: ObserveAuthStateUseCase,
    observeCurrentHouseholdUseCase: ObserveCurrentHouseholdUseCase,
    observeMembersUseCase: ObserveMembersUseCase,
    observeAllMembersUseCase: ObserveAllMembersUseCase,
    observeInvitesUseCase: ObserveInvitesUseCase,
    observeThemeSettingsUseCase: ObserveThemeSettingsUseCase,
    observeReminderSettingsUseCase: ObserveReminderSettingsUseCase,
    private val signOutUseCase: SignOutUseCase,
    private val addMemberUseCase: AddMemberUseCase,
    private val createInviteUseCase: CreateInviteUseCase,
    private val createMemberInviteUseCase: CreateMemberInviteUseCase,
    private val removeMemberUseCase: RemoveMemberUseCase,
    private val setMemberRoleUseCase: SetMemberRoleUseCase,
    private val transferOwnershipUseCase: TransferOwnershipUseCase,
    private val leaveHouseholdUseCase: LeaveHouseholdUseCase,
    private val deleteHouseholdUseCase: DeleteHouseholdUseCase,
    private val deleteAccountUseCase: DeleteAccountUseCase,
    private val updateDisplayNameUseCase: UpdateDisplayNameUseCase,
    private val updateCurrentMemberDisplayNameUseCase: UpdateCurrentMemberDisplayNameUseCase,
    private val updateHouseholdNameUseCase: UpdateHouseholdNameUseCase,
    private val setThemeModeUseCase: SetThemeModeUseCase,
    private val setDynamicColorUseCase: SetDynamicColorUseCase,
) : ViewModel() {
    private val _events = Channel<SettingsUiEvent>(Channel.BUFFERED)
    val events: Flow<SettingsUiEvent> = _events.receiveAsFlow()

    private var hydratedUserId: String? = null
    private var currentHouseholdId: String? = null
    private val accountDisplayNameInput = MutableStateFlow("")
    private val householdNameInput = MutableStateFlow("")
    private val memberInput = MutableStateFlow("")
    private val isDeletingHousehold = MutableStateFlow(false)
    private val isSigningOut = MutableStateFlow(false)

    private val currentHousehold = observeCurrentHouseholdUseCase()
        .onEach { household -> currentHouseholdId = household?.id }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        observeAuthStateUseCase()
            .onEach { state ->
                when (state) {
                    is AuthState.Authenticated -> {
                        if (hydratedUserId != state.user.id || accountDisplayNameInput.value.isBlank()) {
                            accountDisplayNameInput.value =
                                state.user.displayName.takeIf { it != state.user.email.orEmpty() }.orEmpty()
                            hydratedUserId = state.user.id
                        }
                    }
                    else -> {
                        hydratedUserId = null
                        accountDisplayNameInput.value = ""
                    }
                }
            }
            .launchIn(viewModelScope)
    }

    private val householdState = currentHousehold
        .flatMapLatest { household ->
            if (household == null) {
                combine(
                    accountDisplayNameInput,
                    householdNameInput,
                    memberInput,
                ) { currentAccountName, currentHouseholdName, currentMember ->
                    SettingsUiState(
                        accountDisplayNameInput = currentAccountName,
                        householdNameInput = currentHouseholdName,
                        memberInput = currentMember,
                    )
                }
            } else {
                if (householdNameInput.value.isBlank()) {
                    householdNameInput.value = household.name
                }
                combine(
                    observeMembersUseCase(household.id),
                    observeAllMembersUseCase(household.id),
                    observeInvitesUseCase(household.id),
                    combine(
                        accountDisplayNameInput,
                        householdNameInput,
                        memberInput,
                    ) { currentAccountName, currentHouseholdName, currentMember ->
                        SettingsUiState(
                            accountDisplayNameInput = currentAccountName,
                            householdNameInput = currentHouseholdName,
                            memberInput = currentMember,
                        )
                    },
                ) { members, allMembers, invites, draftState ->
                    draftState.copy(
                        household = household,
                        members = members,
                        allMembers = allMembers,
                        invites = invites.sortedByDescending { it.createdAt },
                    )
                }
            }
        }

    val uiState: StateFlow<SettingsUiState> = combine(
        observeAuthStateUseCase(),
        householdState,
        observeThemeSettingsUseCase(),
        observeReminderSettingsUseCase(),
        combine(isDeletingHousehold, isSigningOut, ::Pair),
    ) { state, householdUiState, themeSettings, reminderSettings, (deletingHousehold, signingOut) ->
        val stateWithSettings = householdUiState.copy(
            themeSettings = themeSettings,
            reminderSettings = reminderSettings,
            isDeletingHousehold = deletingHousehold,
            isSigningOut = signingOut,
        )
        when (state) {
            is AuthState.Authenticated -> {
                val memberName = stateWithSettings.members.find { it.isCurrentUser }
                    ?.displayName?.takeIf { it.isNotBlank() }
                val resolvedName = memberName
                    ?: state.user.displayName.takeIf { it != state.user.email.orEmpty() }
                    ?: state.user.email.orEmpty()
                stateWithSettings.copy(
                    userLabel = resolvedName,
                    userEmail = state.user.email,
                    accountDisplayNameInput = accountDisplayNameInput.value,
                    isPreview = state.user.isPreview,
                )
            }
            AuthState.RequiresConfiguration -> stateWithSettings.copy(requiresConfiguration = true)
            AuthState.SignedOut -> stateWithSettings.copy(isSignedOut = true)
            AuthState.Initializing -> stateWithSettings
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SettingsUiState(),
    )

    fun dispatch(intent: SettingsUiIntent) {
        when (intent) {
            is SettingsUiIntent.AccountDisplayNameChanged,
            is SettingsUiIntent.HouseholdNameChanged,
            is SettingsUiIntent.MemberInputChanged,
            -> handleInputIntent(intent)
            else -> handleActionIntent(intent)
        }
    }

    private fun handleInputIntent(intent: SettingsUiIntent) {
        when (intent) {
            is SettingsUiIntent.AccountDisplayNameChanged -> accountDisplayNameInput.value = intent.value
            is SettingsUiIntent.HouseholdNameChanged -> householdNameInput.value = intent.value
            is SettingsUiIntent.MemberInputChanged -> memberInput.value = intent.value
            else -> Unit
        }
    }

    @Suppress("CyclomaticComplexMethod")
    private fun handleActionIntent(intent: SettingsUiIntent) {
        when (intent) {
            SettingsUiIntent.SaveAccountDisplayName -> saveAccountDisplayName()
            SettingsUiIntent.SignOut -> signOut()
            SettingsUiIntent.SaveHouseholdName -> saveHouseholdName()
            SettingsUiIntent.AddMember -> addMember()
            SettingsUiIntent.RefreshInvite -> refreshInvite()
            is SettingsUiIntent.RemoveMember -> removeMember(intent.memberId)
            is SettingsUiIntent.SetMemberRole -> setMemberRole(intent)
            is SettingsUiIntent.GenerateMemberInvite -> generateMemberInvite(intent.memberId)
            is SettingsUiIntent.TransferOwnership -> transferOwnership(intent.newOwnerMemberId)
            SettingsUiIntent.LeaveHousehold -> leaveHousehold()
            SettingsUiIntent.DeleteHousehold -> deleteHousehold()
            SettingsUiIntent.DeleteAccount -> deleteAccount()
            is SettingsUiIntent.SetThemeMode -> viewModelScope.launch { setThemeModeUseCase(intent.mode) }
            is SettingsUiIntent.SetDynamicColor -> viewModelScope.launch { setDynamicColorUseCase(intent.enabled) }
            else -> Unit
        }
    }

    private fun generateMemberInvite(memberId: String) {
        val household = uiState.value.household ?: return
        viewModelScope.launch {
            val result = createMemberInviteUseCase(household.id, memberId)
            if (result is AppResult.Success) {
                _events.send(SettingsUiEvent.MemberInviteGenerated(result.value.code))
            } else if (result is AppResult.Error) {
                _events.send(SettingsUiEvent.Error(result.error))
            }
        }
    }

    private fun refreshInvite() {
        uiState.value.household?.let { h ->
            viewModelScope.launch {
                val result = createInviteUseCase(h.id)
                if (result is AppResult.Error) _events.send(SettingsUiEvent.Error(result.error))
            }
        }
    }

    private fun saveAccountDisplayName() {
        val sanitizedName = accountDisplayNameInput.value.trim()
        if (sanitizedName.isBlank()) return
        val householdId = currentHouseholdId
        viewModelScope.launch {
            val authUpdate = updateDisplayNameUseCase(sanitizedName)
            if (authUpdate is AppResult.Error) {
                _events.send(SettingsUiEvent.Error(authUpdate.error))
                return@launch
            }
            if (householdId != null) {
                val memberUpdate = updateCurrentMemberDisplayNameUseCase(householdId, sanitizedName)
                if (memberUpdate is AppResult.Error) {
                    _events.send(SettingsUiEvent.Error(memberUpdate.error))
                    return@launch
                }
            }
            _events.send(SettingsUiEvent.NameSaved)
        }
    }

    private fun saveHouseholdName() {
        val household = uiState.value.household ?: return
        viewModelScope.launch {
            val result = updateHouseholdNameUseCase(household.id, uiState.value.householdNameInput)
            if (result is AppResult.Success) {
                _events.send(SettingsUiEvent.NameSaved)
            } else if (result is AppResult.Error) {
                _events.send(SettingsUiEvent.Error(result.error))
            }
        }
    }

    private fun addMember() {
        val household = uiState.value.household ?: return
        viewModelScope.launch {
            val result = addMemberUseCase(household.id, uiState.value.memberInput)
            if (result is AppResult.Success) {
                memberInput.value = ""
                _events.send(SettingsUiEvent.MemberAdded)
            } else if (result is AppResult.Error) {
                _events.send(SettingsUiEvent.Error(result.error))
            }
        }
    }

    private fun removeMember(memberId: String) {
        val household = uiState.value.household ?: return
        viewModelScope.launch {
            val result = removeMemberUseCase(household.id, memberId)
            if (result is AppResult.Success) {
                _events.send(SettingsUiEvent.MemberRemoved)
            } else if (result is AppResult.Error) {
                _events.send(SettingsUiEvent.Error(result.error))
            }
        }
    }

    private fun setMemberRole(intent: SettingsUiIntent.SetMemberRole) {
        val household = uiState.value.household ?: return
        viewModelScope.launch {
            val result = setMemberRoleUseCase(household.id, intent.memberId, intent.role)
            if (result is AppResult.Error) _events.send(SettingsUiEvent.Error(result.error))
        }
    }

    private fun transferOwnership(newOwnerMemberId: String) {
        val household = uiState.value.household ?: return
        viewModelScope.launch {
            val result = transferOwnershipUseCase(household.id, newOwnerMemberId)
            if (result is AppResult.Success) {
                _events.send(SettingsUiEvent.OwnershipTransferred)
            } else if (result is AppResult.Error) {
                _events.send(SettingsUiEvent.Error(result.error))
            }
        }
    }

    private fun leaveHousehold() {
        val household = uiState.value.household ?: return
        viewModelScope.launch {
            // On success the reactive observeCurrentHousehold -> ONBOARDING redirect handles
            // navigation; only surface an error (e.g. offline).
            val result = leaveHouseholdUseCase(household.id)
            if (result is AppResult.Error) {
                _events.send(SettingsUiEvent.Error(result.error))
            }
        }
    }

    // Clearing the push token first can take a few seconds offline - show it, and ignore repeat taps.
    private fun signOut() {
        if (isSigningOut.value) return
        isSigningOut.value = true
        viewModelScope.launch {
            signOutUseCase()
            isSigningOut.value = false
        }
    }

    private fun deleteHousehold() {
        val household = uiState.value.household
        if (household == null || isDeletingHousehold.value) return
        isDeletingHousehold.value = true
        viewModelScope.launch {
            // Same reactive ONBOARDING redirect as leaveHousehold on success.
            val result = deleteHouseholdUseCase(household.id)
            isDeletingHousehold.value = false
            if (result is AppResult.Error) {
                _events.send(SettingsUiEvent.Error(result.error))
            }
        }
    }

    private fun deleteAccount() {
        viewModelScope.launch {
            // On success the authState -> SignedOut redirect (via ObserveStartupDestinationUseCase)
            // tears the screen down; only surface an error (e.g. offline, function failure).
            val result = deleteAccountUseCase()
            if (result is AppResult.Error) {
                _events.send(SettingsUiEvent.Error(result.error))
            }
        }
    }
}
