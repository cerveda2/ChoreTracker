package cz.dcervenka.choretracker.core.data.repository

import androidx.room.withTransaction
import cz.dcervenka.choretracker.core.common.AppResult
import cz.dcervenka.choretracker.core.common.EmptyResult
import cz.dcervenka.choretracker.core.data.contract.AuthRepository
import cz.dcervenka.choretracker.core.data.contract.HouseholdRepository
import cz.dcervenka.choretracker.core.data.contract.ReminderSettingsRepository
import cz.dcervenka.choretracker.core.data.contract.SyncRepository
import cz.dcervenka.choretracker.core.data.di.ApplicationScope
import cz.dcervenka.choretracker.core.data.mapper.asModel
import cz.dcervenka.choretracker.core.database.dao.HouseholdDao
import cz.dcervenka.choretracker.core.database.dao.InviteDao
import cz.dcervenka.choretracker.core.database.dao.MemberDao
import cz.dcervenka.choretracker.core.database.dao.PendingSyncOperationDao
import cz.dcervenka.choretracker.core.database.database.ChoreTrackerDatabase
import cz.dcervenka.choretracker.core.database.entity.HouseholdEntity
import cz.dcervenka.choretracker.core.database.entity.InviteEntity
import cz.dcervenka.choretracker.core.database.entity.MemberEntity
import cz.dcervenka.choretracker.core.database.entity.PendingSyncOperationEntity
import cz.dcervenka.choretracker.core.model.auth.AppUser
import cz.dcervenka.choretracker.core.model.auth.AuthState
import cz.dcervenka.choretracker.core.model.error.AppError
import cz.dcervenka.choretracker.core.model.household.Household
import cz.dcervenka.choretracker.core.model.household.HouseholdMember
import cz.dcervenka.choretracker.core.model.household.HouseholdRestoreStatus
import cz.dcervenka.choretracker.core.model.household.HouseholdRole
import cz.dcervenka.choretracker.core.model.household.Invite
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Clock

private const val INVITE_CODE_LENGTH = 8

@Suppress("TooManyFunctions", "ReturnCount")
@Singleton
class OfflineFirstHouseholdRepository @Inject constructor(
    private val householdDao: HouseholdDao,
    private val memberDao: MemberDao,
    private val inviteDao: InviteDao,
    private val pendingSyncOperationDao: PendingSyncOperationDao,
    private val authRepository: AuthRepository,
    private val syncRepository: SyncRepository,
    private val database: ChoreTrackerDatabase,
    private val reminderSettingsRepository: ReminderSettingsRepository,
    @ApplicationScope private val scope: CoroutineScope,
) : HouseholdRepository {

    private val restoreStatus = MutableStateFlow(HouseholdRestoreStatus())
    private var hasRefreshedFromRemoteThisSession = false

    override fun observeCurrentHousehold(): Flow<Household?> = authRepository.authState.flatMapLatest { authState ->
        flow {
            val user = (authState as? AuthState.Authenticated)?.user
            when {
                // Not signed out, just not restored yet: wiping here would lose changes waiting to upload.
                authState is AuthState.Initializing -> Unit
                user == null -> {
                    database.clearAll()
                    // Muted reminders are personal - the next account on this device must not inherit them.
                    reminderSettingsRepository.clearMutedChoreIds()
                    hasRefreshedFromRemoteThisSession = false
                    restoreStatus.value = HouseholdRestoreStatus()
                    emit(null)
                }
                user.isPreview -> {
                    restoreStatus.value = HouseholdRestoreStatus()
                    emit(
                        Household(
                            id = "preview-household",
                            name = "Sunny Flat",
                            ownerUserId = "preview-user",
                            inviteCode = "HOME42",
                            createdAt = Clock.System.now(),
                        ),
                    )
                }
                else -> {
                    if (householdDao.getCurrentHouseholdForUser(user.id) == null) {
                        syncRepository.syncPendingOperations()
                        // Detached: the collector can be a screen that closes mid-restore, which would cancel it
                        // and leave isRestoring on with nothing left to turn it off.
                        scope.async { restoreHousehold(user.id) }.await()
                    } else {
                        restoreStatus.value = HouseholdRestoreStatus()
                        if (!hasRefreshedFromRemoteThisSession) {
                            hasRefreshedFromRemoteThisSession = true
                            Timber.d(
                                "observeCurrentHousehold: household exists locally, refreshing from remote " +
                                    "in the background for user=${user.id}"
                            )
                            // Cached local data is emitted below immediately; don't make the caller wait on
                            // a remote round-trip (syncPendingOperations' email sync alone can block up to
                            // its 20s task timeout on bad connectivity) just to see what's already on disk.
                            // The Room Flow this emits from re-emits on its own once the background refresh
                            // writes fresh data, same as real-time sync already does.
                            scope.launch {
                                syncRepository.syncPendingOperations()
                                syncRepository.restoreHouseholdForUser(user.id)
                            }
                        }
                    }
                    stampCurrentUserEmail(user)
                    stampCurrentUserDisplayName(user)
                    emitAll(householdDao.observeHouseholdForUser(user.id).map { it?.asModel() })
                }
            }
        }
    }

    private suspend fun restoreHousehold(userId: String) {
        Timber.d("observeCurrentHousehold: no local household, restoring for user=$userId")
        restoreStatus.value = HouseholdRestoreStatus(isRestoring = true)
        when (val restoreResult = syncRepository.restoreHouseholdForUser(userId)) {
            is AppResult.Error -> {
                Timber.e("observeCurrentHousehold: restore failed - ${restoreResult.error}")
                restoreStatus.value = HouseholdRestoreStatus(isRestoring = false, error = restoreResult.error)
            }
            is AppResult.Success -> {
                Timber.d("observeCurrentHousehold: restore succeeded")
                restoreStatus.value = HouseholdRestoreStatus()
            }
        }
    }

    override fun observeRestoreStatus(): Flow<HouseholdRestoreStatus> = restoreStatus

    override suspend fun getCurrentHousehold(): Household? {
        val user = currentUser()
        return if (user == null || user.isPreview) {
            null
        } else {
            householdDao.getCurrentHouseholdForUser(user.id)?.asModel()
        }
    }

    override fun observeMembers(householdId: String): Flow<List<HouseholdMember>> =
        memberDao.observeMembers(householdId).map { members ->
            // Soft-removed members are kept in Room (so chore history keeps resolving their name -
            // OfflineFirstStatsRepository/OfflineFirstChoreCompletionRepository read the DAO
            // directly, unfiltered) but drop out of the current-member lists every UI picker uses.
            members.filter { it.removedAt == null }.map(MemberEntity::asModel)
        }

    override fun observeAllMembers(householdId: String): Flow<List<HouseholdMember>> =
        memberDao.observeMembers(householdId).map { members -> members.map(MemberEntity::asModel) }

    override fun observeInvites(householdId: String): Flow<List<Invite>> =
        inviteDao.observeInvites(householdId).map { invites -> invites.map(InviteEntity::asModel) }

    override suspend fun createHousehold(name: String, ownerDisplayName: String): AppResult<Household> {
        Timber.d("createHousehold: name=$name ownerDisplayName=$ownerDisplayName")
        val user = currentUser()
        return when {
            user == null -> AppResult.Error(AppError.NOT_SIGNED_IN).also {
                Timber.w("createHousehold failed: user not authenticated")
            }
            user.isPreview -> AppResult.Error(AppError.PREVIEW_MODE_RESTRICTED).also {
                Timber.w("createHousehold failed: preview user attempted write operation")
            }
            else -> {
                val householdId = UUID.randomUUID().toString()
                val invite = generateInvite(householdId)
                val household = HouseholdEntity(
                    id = householdId,
                    name = name.ifBlank { "My Household" },
                    ownerUserId = user.id,
                    inviteCode = invite.code,
                    createdAt = Clock.System.now(),
                )
                // One transaction, so the real-time listeners never see the household without its queued upload,
                // which is what makes them wait for it.
                database.withTransaction {
                    householdDao.upsert(household)
                    memberDao.upsert(
                        MemberEntity(
                            id = UUID.randomUUID().toString(),
                            householdId = householdId,
                            userId = user.id,
                            displayName = ownerDisplayName.ifBlank { user.displayName },
                            role = HouseholdRole.OWNER.name,
                            isCurrentUser = true,
                            email = user.email,
                        ),
                    )
                    inviteDao.upsert(invite)
                    enqueueOperation("household", householdId, "upsert", household.id)
                }
                scope.launch { syncRepository.syncPendingOperations() }
                AppResult.Success(household.asModel())
            }
        }
    }

    override suspend fun joinHousehold(code: String, currentUserDisplayName: String): AppResult<Household> {
        Timber.d("joinHousehold: code=$code displayName=$currentUserDisplayName")
        val fetchResult = if (inviteDao.findByCode(code.trim()) == null) {
            syncRepository.ensureInviteLocal(code.trim())
        } else {
            null
        }
        val invite = inviteDao.findByCode(code.trim())
        val user = currentUser()
        return when {
            // ensureInviteLocal already reports a genuinely unknown code as INVITE_NOT_FOUND - any
            // other error (e.g. NETWORK while offline) is the real reason the invite isn't local.
            invite == null -> (fetchResult as? AppResult.Error ?: AppResult.Error(AppError.INVITE_NOT_FOUND)).also {
                Timber.w("joinHousehold: invite unavailable for code=$code - ${it.error}")
            }
            user == null -> AppResult.Error(AppError.NOT_SIGNED_IN).also {
                Timber.w("joinHousehold: user not authenticated")
            }
            user.isPreview -> AppResult.Error(AppError.PREVIEW_MODE_RESTRICTED).also {
                Timber.w("joinHousehold failed: preview user attempted write operation")
            }
            else -> performJoin(invite, user, currentUserDisplayName)
        }
    }

    private suspend fun performJoin(
        invite: InviteEntity,
        user: AppUser,
        currentUserDisplayName: String,
    ): AppResult<Household> {
        // Leaving or removal keeps the member doc, and rules only let it come back under its original id.
        val previousMemberId = when (val result = syncRepository.fetchOwnMemberId(invite.householdId, user.id)) {
            is AppResult.Error -> return result
            is AppResult.Success -> result.value
        }
        memberDao.resolveMemberForInvite(invite, user, currentUserDisplayName, previousMemberId)
        val resolvedMember = memberDao.findByUserId(invite.householdId, user.id)
        if (invite.targetMemberId != null && resolvedMember != null && resolvedMember.id != invite.targetMemberId) {
            inviteDao.updateTargetMemberId(invite.id, resolvedMember.id)
        }
        val consumedByMemberId = resolvedMember?.id ?: invite.targetMemberId ?: user.id
        inviteDao.markConsumed(invite.id, Clock.System.now(), consumedByMemberId)
        enqueueOperation("member", invite.householdId, "join", user.id)
        enqueueOperation("invite", invite.householdId, "consumed", invite.id)
        // Awaited, not fire-and-forget: firestore.rules' isHouseholdMember gate on the household
        // read below only starts passing once this member-join write has actually landed. Racing
        // the two let the pull's listener observe a not-yet-a-member state, fail PERMISSION_DENIED,
        // and get misread by fetchHouseholdSnapshot's isPermissionDenied() heuristic (PR #80,
        // intended for an existing member actually being removed) as "you're not a member" -
        // surfacing as "household for that invite is no longer available" on an otherwise-
        // successful join.
        syncRepository.syncPendingOperations()
        val restoreResult = if (householdDao.getHousehold(invite.householdId) == null) {
            // Unlike the push above, this pull can't be backgrounded - there's nothing local to
            // return below until the household this invite belongs to has actually been fetched.
            syncRepository.restoreHouseholdForUser(user.id)
        } else {
            null
        }
        return householdDao.getHousehold(invite.householdId)
            ?.let { AppResult.Success(it.asModel()) }
            ?: run {
                // Left queued, a denied join is retried first on every sync, which stops at it and never
                // pushes anything queued after it.
                pendingSyncOperationDao.deleteByEntityId(invite.householdId)
                memberDao.findByUserId(invite.householdId, user.id)?.let { memberDao.deleteById(it.id) }
                inviteDao.deleteById(invite.id)
                (restoreResult as? AppResult.Error) ?: AppResult.Error(AppError.INVITE_HOUSEHOLD_UNAVAILABLE)
            }
    }

    override suspend fun addMember(householdId: String, displayName: String): EmptyResult {
        Timber.d("addMember: householdId=$householdId displayName=$displayName")
        managerError(householdId)?.let { return it }
        val user = currentUser()
        if (user?.isPreview == true) {
            return AppResult.Error(AppError.PREVIEW_MODE_RESTRICTED).also {
                Timber.w("addMember failed: preview user attempted write operation")
            }
        }
        val memberId = UUID.randomUUID().toString()
        memberDao.upsert(
            MemberEntity(
                id = memberId,
                householdId = householdId,
                userId = null,
                displayName = displayName,
                role = HouseholdRole.MEMBER.name,
                isCurrentUser = false,
            ),
        )
        enqueueOperation("member", householdId, "upsert", memberId)
        scope.launch { syncRepository.syncPendingOperations() }
        return AppResult.Success(Unit)
    }

    override suspend fun createInvite(householdId: String): AppResult<Invite> {
        managerError(householdId)?.let { return it }
        val user = currentUser()
        if (user?.isPreview == true) {
            return AppResult.Error(AppError.PREVIEW_MODE_RESTRICTED).also {
                Timber.w("createInvite failed: preview user attempted write operation")
            }
        }
        val invite = generateInvite(householdId)
        householdDao.updateInviteCode(householdId, invite.code)
        inviteDao.upsert(invite)
        enqueueOperation("invite", householdId, "upsert", invite.code)
        scope.launch {
            syncRepository.syncPendingOperations()
            user?.id?.let { syncRepository.restoreHouseholdForUser(it) }
        }
        return AppResult.Success(invite.asModel())
    }

    override suspend fun createMemberInvite(householdId: String, memberId: String): AppResult<Invite> {
        managerError(householdId)?.let { return it }
        val user = currentUser()
        if (user?.isPreview == true) {
            Timber.w("createMemberInvite failed: preview user attempted write operation")
            return AppResult.Error(AppError.PREVIEW_MODE_RESTRICTED)
        }
        val existing = inviteDao.findPendingByTargetMember(householdId, memberId)
        return if (existing != null) {
            AppResult.Success(existing.asModel())
        } else {
            val invite = generateInvite(householdId, targetMemberId = memberId)
            inviteDao.upsert(invite)
            enqueueOperation("invite", householdId, "upsert", invite.code)
            scope.launch { syncRepository.syncPendingOperations() }
            AppResult.Success(invite.asModel())
        }
    }

    override suspend fun updateHouseholdName(householdId: String, name: String): EmptyResult {
        Timber.d("updateHouseholdName: householdId=$householdId name=$name")
        managerError(householdId)?.let { return it }
        val user = currentUser()
        if (user?.isPreview == true) {
            return AppResult.Error(AppError.PREVIEW_MODE_RESTRICTED).also {
                Timber.w("updateHouseholdName failed: preview user attempted write operation")
            }
        }
        val sanitizedName = name.trim().ifBlank { "My Household" }
        householdDao.updateName(householdId, sanitizedName)
        enqueueOperation("household", householdId, "rename", sanitizedName)
        scope.launch { syncRepository.syncPendingOperations() }
        return AppResult.Success(Unit)
    }

    override suspend fun updateCurrentMemberDisplayName(householdId: String, displayName: String): EmptyResult {
        val user = currentUser()
        return when {
            user == null -> AppResult.Error(AppError.NOT_SIGNED_IN)
            else -> {
                val existing = memberDao.findByUserId(householdId, user.id)
                    ?: memberDao.findCurrentUser(householdId)
                if (existing == null) {
                    AppResult.Error(AppError.OWN_MEMBERSHIP_NOT_FOUND)
                } else {
                    val sanitizedName = displayName.trim().ifBlank { user.displayName }
                    memberDao.upsert(existing.copy(displayName = sanitizedName))
                    enqueueOperation("member", householdId, "rename", sanitizedName)
                    scope.launch { syncRepository.syncPendingOperations() }
                    AppResult.Success(Unit)
                }
            }
        }
    }

    override suspend fun removeMember(householdId: String, memberId: String): EmptyResult {
        Timber.d("removeMember: householdId=$householdId memberId=$memberId")
        val own = when (val membership = ownMembership(householdId)) {
            is AppResult.Error -> return membership
            is AppResult.Success -> membership.value
        }
        if (own.role != HouseholdRole.OWNER.name && own.role != HouseholdRole.ADMIN.name) {
            return AppResult.Error(AppError.NOT_HOUSEHOLD_MANAGER)
        }
        val user = currentUser()
        if (user?.isPreview == true) {
            Timber.w("removeMember failed: preview user attempted write operation")
            return AppResult.Error(AppError.PREVIEW_MODE_RESTRICTED)
        }
        val member = memberDao.getMembers(householdId).find { it.id == memberId }
        val targetIsOwner = member?.role == HouseholdRole.OWNER.name
        val adminCannotRemoveTarget = own.role == HouseholdRole.ADMIN.name &&
            member?.role != HouseholdRole.MEMBER.name
        val cannotRemove = member?.id == own.id || targetIsOwner || adminCannotRemoveTarget
        return if (member == null) {
            AppResult.Error(AppError.MEMBER_NOT_FOUND)
        } else if (cannotRemove) {
            AppResult.Error(AppError.NOT_HOUSEHOLD_MANAGER)
        } else {
            // Soft removal (mirrors OfflineFirstChoreRepository.deleteChore): the row stays so
            // chore history keeps resolving this member's name. The "delete" operationType is
            // kept for pending-op bookkeeping. The owner syncs it in the full snapshot; an admin
            // uses a targeted remote removal.
            memberDao.markRemoved(memberId, Clock.System.now())
            memberDao.updateRole(memberId, HouseholdRole.MEMBER.name)
            enqueueOperation("member", householdId, "delete", member.userId ?: member.id)
            scope.launch { syncRepository.syncPendingOperations() }
            AppResult.Success(Unit)
        }
    }

    override suspend fun setMemberRole(householdId: String, memberId: String, role: HouseholdRole): EmptyResult {
        val own = when (val membership = ownMembership(householdId)) {
            is AppResult.Error -> return membership
            is AppResult.Success -> membership.value
        }
        val target = memberDao.getMembers(householdId).find { it.id == memberId }
            ?: return AppResult.Error(AppError.MEMBER_NOT_FOUND)
        if (role == HouseholdRole.OWNER || target.userId == null || target.removedAt != null) {
            return AppResult.Error(AppError.NOT_HOUSEHOLD_OWNER)
        }
        val mayChange = if (own.role == HouseholdRole.OWNER.name) {
            target.id != own.id
        } else {
            own.role == HouseholdRole.ADMIN.name && own.id == target.id && role == HouseholdRole.MEMBER
        }
        if (!mayChange) return AppResult.Error(AppError.NOT_HOUSEHOLD_OWNER)
        val targetUserId = target.userId ?: return AppResult.Error(AppError.MEMBER_NOT_JOINED)
        val result = syncRepository.setMemberRole(householdId, targetUserId, role.name)
        if (result is AppResult.Success) memberDao.updateRole(target.id, role.name)
        return result
    }

    override suspend fun transferOwnership(householdId: String, newOwnerMemberId: String): EmptyResult {
        Timber.d("transferOwnership: householdId=$householdId newOwnerMemberId=$newOwnerMemberId")
        val user = currentUser()
        val household = householdDao.getHousehold(householdId)
        val members = if (household != null) memberDao.getMembers(householdId) else emptyList()
        val newOwner = members.find { it.id == newOwnerMemberId }
        val newOwnerUserId = newOwner?.userId
        val previousOwner = members.find { it.userId == user?.id }
        return when {
            user == null -> AppResult.Error(AppError.NOT_SIGNED_IN)
            user.isPreview -> AppResult.Error(AppError.PREVIEW_MODE_RESTRICTED)
            household == null -> AppResult.Error(AppError.HOUSEHOLD_NOT_FOUND)
            previousOwner == null -> AppResult.Error(AppError.OWN_MEMBERSHIP_NOT_FOUND)
            // Checked against the caller's own (real-time-synced) role, not household.ownerUserId:
            // that field is never updated by real-time sync, so right after a previous transfer it
            // can still read the old owner on this device - see the isOwner comment in
            // LocalSyncRepository.syncHousehold for the full explanation.
            previousOwner.role != HouseholdRole.OWNER.name ->
                AppResult.Error(AppError.NOT_HOUSEHOLD_OWNER)
            newOwner == null -> AppResult.Error(AppError.MEMBER_NOT_FOUND)
            newOwnerUserId == null -> AppResult.Error(AppError.MEMBER_NOT_JOINED)
            newOwnerUserId == user.id -> AppResult.Error(AppError.ALREADY_OWNER)
            // Awaited: a fire-and-forget local flip would route the owner's next sync through
            // performMemberSync (which writes neither ownerUserId nor role) and lose the change.
            else -> when (
                val result = syncRepository.transferOwnership(
                    householdId = householdId,
                    newOwnerUserId = newOwnerUserId,
                    newOwnerMemberDocId = newOwnerUserId,
                    previousOwnerMemberDocId = previousOwner.userId ?: previousOwner.id,
                )
            ) {
                is AppResult.Error -> result
                is AppResult.Success -> {
                    householdDao.updateOwner(householdId, newOwnerUserId)
                    memberDao.updateRole(newOwner.id, HouseholdRole.OWNER.name)
                    memberDao.updateRole(previousOwner.id, HouseholdRole.ADMIN.name)
                    AppResult.Success(Unit)
                }
            }
        }
    }

    override suspend fun leaveHousehold(householdId: String): EmptyResult {
        Timber.d("leaveHousehold: householdId=$householdId")
        val member = when (val own = ownMembership(householdId)) {
            is AppResult.Error -> return own
            is AppResult.Success -> own.value
        }
        return when {
            // Checked against the caller's own (real-time-synced) role, not household.ownerUserId -
            // see the matching comment on transferOwnership above.
            member.role == HouseholdRole.OWNER.name -> AppResult.Error(AppError.OWNER_CANNOT_LEAVE)
            // selfMemberDocId == the uid for a linked member (memberDocumentId = userId ?: id, and
            // a leaver always has a userId), which is also the users/{uid} doc key.
            else -> syncRepository.leaveHousehold(householdId, member.userId ?: member.id)
        }
    }

    override suspend fun deleteHousehold(householdId: String): EmptyResult {
        Timber.d("deleteHousehold: householdId=$householdId")
        val member = when (val own = ownMembership(householdId)) {
            is AppResult.Error -> return own
            is AppResult.Success -> own.value
        }
        // Own role, not household.ownerUserId - see the matching comment on transferOwnership.
        return if (member.role != HouseholdRole.OWNER.name) {
            AppResult.Error(AppError.NOT_HOUSEHOLD_OWNER)
        } else {
            syncRepository.deleteHousehold(householdId)
        }
    }

    // The caller's own member row in householdId, or the error leave/delete report without one.
    private suspend fun ownMembership(householdId: String): AppResult<MemberEntity> {
        val user = currentUser()
        return when {
            user == null -> AppResult.Error(AppError.NOT_SIGNED_IN)
            user.isPreview -> AppResult.Error(AppError.PREVIEW_MODE_RESTRICTED)
            householdDao.getHousehold(householdId) == null -> AppResult.Error(AppError.HOUSEHOLD_NOT_FOUND)
            else -> memberDao.findByUserId(householdId, user.id)?.let { AppResult.Success(it) }
                ?: AppResult.Error(AppError.OWN_MEMBERSHIP_NOT_FOUND)
        }
    }

    private suspend fun managerError(householdId: String): AppResult.Error? =
        when (val membership = ownMembership(householdId)) {
            is AppResult.Error -> membership
            is AppResult.Success -> if (
                membership.value.role == HouseholdRole.OWNER.name ||
                membership.value.role == HouseholdRole.ADMIN.name
            ) {
                null
            } else {
                AppResult.Error(AppError.NOT_HOUSEHOLD_MANAGER)
            }
        }

    private suspend fun stampCurrentUserEmail(user: AppUser) {
        val email = user.email ?: return
        val householdId = householdDao.getCurrentHouseholdForUser(user.id)?.id ?: return
        memberDao.findByUserId(householdId, user.id)?.let { member ->
            if (member.email != email) memberDao.upsert(member.copy(email = email))
        }
    }

    private suspend fun stampCurrentUserDisplayName(user: AppUser) {
        val name = user.displayName.takeIf { it.isNotBlank() && it != user.email.orEmpty() } ?: return
        val householdId = householdDao.getCurrentHouseholdForUser(user.id)?.id ?: return
        memberDao.findByUserId(householdId, user.id)?.let { member ->
            if (member.displayName != name) {
                memberDao.upsert(member.copy(displayName = name))
                enqueueOperation("member", householdId, "rename", name)
                scope.launch { syncRepository.syncPendingOperations() }
            }
        }
    }

    private suspend fun currentUser(): AppUser? =
        (authRepository.authState.first() as? AuthState.Authenticated)?.user

    private suspend fun enqueueOperation(
        entityType: String,
        entityId: String,
        operationType: String,
        payload: String,
    ) {
        pendingSyncOperationDao.upsert(
            PendingSyncOperationEntity(
                id = UUID.randomUUID().toString(),
                entityType = entityType,
                entityId = entityId,
                operationType = operationType,
                payload = payload,
                createdAt = Clock.System.now(),
            ),
        )
    }
}

private suspend fun MemberDao.resolveMemberForInvite(
    invite: InviteEntity,
    user: AppUser,
    currentUserDisplayName: String,
    previousMemberId: String?,
) {
    val targetMemberId = invite.targetMemberId
    if (targetMemberId != null && previousMemberId == null) {
        val placeholder = findById(invite.householdId, targetMemberId)
        when {
            placeholder != null && placeholder.userId == null ->
                claimPlaceholder(
                    targetMemberId,
                    user.id,
                    user.email,
                    currentUserDisplayName.ifBlank { user.displayName },
                    invite.id,
                )
            findByUserId(invite.householdId, user.id) == null ->
                upsert(
                    MemberEntity(
                        id = targetMemberId,
                        householdId = invite.householdId,
                        userId = user.id,
                        displayName = currentUserDisplayName.ifBlank { user.displayName },
                        role = HouseholdRole.MEMBER.name,
                        isCurrentUser = true,
                        email = user.email,
                        joinedViaInviteId = invite.id,
                    ),
                )
        }
    } else if (findByUserId(invite.householdId, user.id) == null) {
        upsert(
            MemberEntity(
                id = previousMemberId ?: UUID.randomUUID().toString(),
                householdId = invite.householdId,
                userId = user.id,
                displayName = currentUserDisplayName.ifBlank { user.displayName },
                role = HouseholdRole.MEMBER.name,
                isCurrentUser = true,
                email = user.email,
                joinedViaInviteId = invite.id,
            ),
        )
    }
}

private fun generateInvite(householdId: String, targetMemberId: String? = null): InviteEntity =
    InviteEntity(
        id = UUID.randomUUID().toString(),
        householdId = householdId,
        code = UUID.randomUUID().toString().take(INVITE_CODE_LENGTH).uppercase(),
        createdAt = Clock.System.now(),
        consumedAt = null,
        targetMemberId = targetMemberId,
    )
