package cz.dcervenka.choretracker.feature.settings.impl.contract

import cz.dcervenka.choretracker.core.common.UiState
import cz.dcervenka.choretracker.core.model.household.Household
import cz.dcervenka.choretracker.core.model.household.HouseholdMember
import cz.dcervenka.choretracker.core.model.household.HouseholdRole
import cz.dcervenka.choretracker.core.model.household.Invite
import cz.dcervenka.choretracker.core.model.settings.ReminderSettings
import cz.dcervenka.choretracker.core.model.settings.ThemeSettings

data class SettingsUiState(
    val userLabel: String? = null,
    val userEmail: String? = null,
    val household: Household? = null,
    val members: List<HouseholdMember> = emptyList(),
    /** Unfiltered, includes soft-removed members - for resolving a departed member's name (invite history). */
    val allMembers: List<HouseholdMember> = emptyList(),
    val invites: List<Invite> = emptyList(),
    val accountDisplayNameInput: String = "",
    val householdNameInput: String = "",
    val memberInput: String = "",
    val requiresConfiguration: Boolean = false,
    val isSignedOut: Boolean = false,
    val themeSettings: ThemeSettings = ThemeSettings(),
    val reminderSettings: ReminderSettings = ReminderSettings(),
    val isDeletingHousehold: Boolean = false,
    val isSigningOut: Boolean = false,
    val isPreview: Boolean = false,
) : UiState {
    // Preview mode's household is the preview user's, though it has no member rows. Its actions are offered and
    // refused with the preview mode message.
    val isOwner: Boolean
        get() = isPreview || members.any { it.isCurrentUser && it.role == HouseholdRole.OWNER }

    val isAdmin: Boolean
        get() = members.any { it.isCurrentUser && it.role == HouseholdRole.ADMIN }

    val isManager: Boolean
        get() = isOwner || members.any { it.isCurrentUser && it.role.isManager }

    /** Linked members (real accounts) other than the current user - the only valid transfer targets. */
    val eligibleTransferTargets: List<HouseholdMember>
        get() = members.filter { !it.isCurrentUser && it.userId != null }

    /** Only a non-owner can leave outright; an owner must transfer first (or delete their account). */
    val canLeaveHousehold: Boolean
        get() = household != null && !isOwner
}
