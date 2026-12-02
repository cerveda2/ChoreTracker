package cz.dcervenka.choretracker.core.sync.repository

import cz.dcervenka.choretracker.core.common.AppResult
import cz.dcervenka.choretracker.core.common.EmptyResult
import cz.dcervenka.choretracker.core.common.performance.NoOpPerformanceMonitor
import cz.dcervenka.choretracker.core.common.performance.PerformanceMonitor
import cz.dcervenka.choretracker.core.common.performance.PerformanceTraceName
import cz.dcervenka.choretracker.core.common.performance.measure
import cz.dcervenka.choretracker.core.data.contract.AuthRepository
import cz.dcervenka.choretracker.core.data.contract.SyncRepository
import cz.dcervenka.choretracker.core.database.dao.ChoreDao
import cz.dcervenka.choretracker.core.database.dao.ChoreRequestDao
import cz.dcervenka.choretracker.core.database.dao.CompletionDao
import cz.dcervenka.choretracker.core.database.dao.CompletionParticipantDao
import cz.dcervenka.choretracker.core.database.dao.HouseholdDao
import cz.dcervenka.choretracker.core.database.dao.InviteDao
import cz.dcervenka.choretracker.core.database.dao.MemberDao
import cz.dcervenka.choretracker.core.database.dao.PendingSyncOperationDao
import cz.dcervenka.choretracker.core.database.dao.PersonalChoreDao
import cz.dcervenka.choretracker.core.database.dao.SyncStateDao
import cz.dcervenka.choretracker.core.database.database.ChoreTrackerDatabase
import cz.dcervenka.choretracker.core.database.entity.ChoreEntity
import cz.dcervenka.choretracker.core.database.entity.ChoreRequestEntity
import cz.dcervenka.choretracker.core.database.entity.CompletionEntity
import cz.dcervenka.choretracker.core.database.entity.CompletionParticipantEntity
import cz.dcervenka.choretracker.core.database.entity.HouseholdEntity
import cz.dcervenka.choretracker.core.database.entity.InviteEntity
import cz.dcervenka.choretracker.core.database.entity.MemberEntity
import cz.dcervenka.choretracker.core.database.entity.PendingSyncOperationEntity
import cz.dcervenka.choretracker.core.database.entity.SyncStateEntity
import cz.dcervenka.choretracker.core.database.mapper.asModel
import cz.dcervenka.choretracker.core.model.auth.AppUser
import cz.dcervenka.choretracker.core.model.auth.AuthState
import cz.dcervenka.choretracker.core.model.chore.Chore
import cz.dcervenka.choretracker.core.model.chore.ChoreCategory
import cz.dcervenka.choretracker.core.model.chore.ChoreCompletion
import cz.dcervenka.choretracker.core.model.error.AppError
import cz.dcervenka.choretracker.core.model.household.Household
import cz.dcervenka.choretracker.core.model.household.HouseholdMember
import cz.dcervenka.choretracker.core.model.household.HouseholdRole
import cz.dcervenka.choretracker.core.model.household.Invite
import cz.dcervenka.choretracker.core.model.sync.HouseholdSnapshot
import cz.dcervenka.choretracker.core.model.sync.SyncState
import cz.dcervenka.choretracker.core.remote.contract.RemoteHouseholdDataSource
import cz.dcervenka.choretracker.core.sync.di.SyncScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.retry
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

@Suppress("TooManyFunctions", "LongParameterList", "LargeClass")
@Singleton
class LocalSyncRepository @Inject constructor(
    private val authRepository: AuthRepository,
    private val householdDao: HouseholdDao,
    private val memberDao: MemberDao,
    private val choreDao: ChoreDao,
    private val completionDao: CompletionDao,
    private val completionParticipantDao: CompletionParticipantDao,
    private val inviteDao: InviteDao,
    private val choreRequestDao: ChoreRequestDao,
    private val pendingSyncOperationDao: PendingSyncOperationDao,
    private val personalChoreDao: PersonalChoreDao,
    private val syncStateDao: SyncStateDao,
    private val remoteHouseholdDataSource: RemoteHouseholdDataSource,
    private val database: ChoreTrackerDatabase,
    @SyncScope private val syncScope: CoroutineScope,
    private val performanceMonitor: PerformanceMonitor = NoOpPerformanceMonitor,
) : SyncRepository {

    private var emailSyncedThisSession = false

    private val syncMutex = Mutex()

    private val realtimeSyncApplier = RealtimeSyncApplier(
        memberDao = memberDao,
        choreDao = choreDao,
        completionDao = completionDao,
        completionParticipantDao = completionParticipantDao,
        inviteDao = inviteDao,
        choreRequestDao = choreRequestDao,
        pendingSyncOperationDao = pendingSyncOperationDao,
        personalChoreDao = personalChoreDao,
        database = database,
    )

    init {
        authRepository.authState
            .flatMapLatest { authState ->
                val user = (authState as? AuthState.Authenticated)?.user
                if (user == null || user.isPreview) {
                    emptyFlow()
                } else {
                    householdDao.observeHouseholdForUser(user.id)
                        .map { it?.id }
                        .distinctUntilChanged()
                        .flatMapLatest { householdId ->
                            if (householdId == null) {
                                emptyFlow()
                            } else {
                                observeRealtimeUpdatesOnceUploaded(householdId, user.id)
                            }
                        }
                }
            }
            // retry, not catch: an unexpected exception here (e.g. a malformed document a
            // future change to asMember/asChore/etc. lets through) would otherwise permanently
            // end this subscription with only a log line - every real-time update after that
            // point would be silently missed for the rest of the process's lifetime. Mirrors
            // FcmTokenRegistrar's identical reasoning for the same shape of subscription.
            .retry { error ->
                Timber.e(error, "LocalSyncRepository: real-time sync subscription failed, retrying")
                delay(5.seconds)
                true
            }
            .launchIn(syncScope)
    }

    // Before a household created here is in Firestore, its members listener comes back empty (denied by the rules, or
    // offline from an empty cache), which reads as having been removed and wipes it. Firestore also never retries a
    // denied listener.
    private fun observeRealtimeUpdatesOnceUploaded(householdId: String, userId: String): Flow<Unit> =
        pendingSyncOperationDao.observeIsFirstUploadPending(householdId)
            .distinctUntilChanged()
            .flatMapLatest { isFirstUploadPending ->
                if (isFirstUploadPending) emptyFlow() else observeRealtimeUpdates(householdId, userId)
            }

    private fun observeRealtimeUpdates(householdId: String, userId: String): Flow<Unit> = merge(
        remoteHouseholdDataSource.observeMembers(householdId, userId)
            .onEach { realtimeSyncApplier.applyMembers(householdId, userId, it) },
        remoteHouseholdDataSource.observeCompletions(householdId)
            .onEach { realtimeSyncApplier.applyCompletions(householdId, it) },
        remoteHouseholdDataSource.observeInvites(householdId)
            .onEach { realtimeSyncApplier.applyInvites(householdId, it) },
        remoteHouseholdDataSource.observeChores(householdId)
            .onEach { realtimeSyncApplier.applyChores(it) },
        remoteHouseholdDataSource.observeRequests(householdId)
            .onEach { realtimeSyncApplier.applyRequests(householdId, it) },
        remoteHouseholdDataSource.observePersonalChores(userId)
            .onEach { realtimeSyncApplier.applyPersonalChores(userId, it) },
        remoteHouseholdDataSource.observePersonalCompletions(userId)
            .onEach { realtimeSyncApplier.applyPersonalCompletions(userId, it) },
    ).map { }

    override fun observeSyncState(householdId: String): Flow<SyncState?> =
        syncStateDao.observeSyncState(householdId).map { state ->
            state?.let {
                SyncState(
                    householdId = it.householdId,
                    lastSyncedAt = it.lastSyncedAt,
                    lastSyncAttemptAt = it.lastSyncAttemptAt,
                    pendingOperations = it.pendingOperations,
                    // The column stores AppError.name; rows written before typed errors hold raw
                    // Firebase text and read back as UNKNOWN until the next sync overwrites them.
                    lastError = it.lastErrorMessage?.let { name ->
                        AppError.entries.firstOrNull { error -> error.name == name } ?: AppError.UNKNOWN
                    },
                )
            }
        }

    // Runs detached from the caller's own coroutine scope (syncScope is a long-lived singleton,
    // see SyncModule) so that a UI-triggered call - e.g. a screen popping its own back stack
    // right after dispatching a mutation - can't cut the remote push short. The caller still
    // suspends until the push finishes; it just can no longer cancel it out from under itself.
    // syncMutex: deleteHousehold waits for a push already running here instead of racing it.
    override suspend fun syncPendingOperations(): EmptyResult = syncScope.async {
        syncMutex.withLock { pushPendingOperations() }
    }.await()

    private suspend fun pushPendingOperations(): EmptyResult {
        // Initializing until Firebase restores the session, e.g. in a process WorkManager just started.
        val authState = authRepository.authState.first { it !is AuthState.Initializing }
        val authenticatedUser = (authState as? AuthState.Authenticated)?.user
        val shouldSkipSync = authenticatedUser == null || authenticatedUser.isPreview
        if (shouldSkipSync) {
            return AppResult.Success(Unit)
        }

        val currentEmail = authenticatedUser.email
        if (!emailSyncedThisSession && currentEmail != null) {
            emailSyncedThisSession = true
            ensureEmailSynced(authenticatedUser.id, currentEmail)
        }

        val operations = pendingSyncOperationDao.getAll()
        Timber.d("syncPendingOperations: ${operations.size} pending operations")
        val operationIdsByHouseholdId = linkedMapOf<String, MutableList<String>>().apply {
            operations.forEach { operation ->
                resolveHouseholdId(operation)?.let { householdId ->
                    getOrPut(householdId) { mutableListOf() }.add(operation.id)
                }
            }
        }

        return if (operations.isEmpty()) {
            AppResult.Success(Unit)
        } else {
            performanceMonitor.measure(PerformanceTraceName.SYNC_UPLOAD) {
                val personalOperations = operations.filter { it.isPersonal() }
                val personalError = pushPersonalOperations(personalOperations, authenticatedUser.id)
                val householdError = operationIdsByHouseholdId.entries.firstNotNullOfOrNull { (householdId, opIds) ->
                    syncHousehold(householdId, opIds, operations, authenticatedUser)
                }
                // After syncHousehold, which writes the same row and would hide a personal failure.
                recordPersonalSyncState(
                    userId = authenticatedUser.id,
                    attempted = personalOperations.isNotEmpty(),
                    householdSynced = operationIdsByHouseholdId.isNotEmpty(),
                    error = personalError,
                )
                householdError ?: personalError ?: AppResult.Success(Unit)
            }
        }
    }

    // Personal chores belong to the user, not a household, so they go straight to users/{uid} and never ride the
    // household sync. A change the rules reject can't succeed on a retry, so it's dropped like a household one. Each
    // chore or completion uploads once however many changes are queued for it, and the first failure stops the rest,
    // since offline every upload would wait out the task timeout.
    private suspend fun pushPersonalOperations(
        operations: List<PendingSyncOperationEntity>,
        userId: String,
    ): AppResult.Error? {
        for ((key, queued) in operations.groupBy { it.entityType to it.entityId }) {
            val (entityType, entityId) = key
            val result = when {
                entityType == "personal_chore" -> personalChoreDao.getChore(entityId, userId)
                    ?.let { remoteHouseholdDataSource.upsertPersonalChore(userId, it.asModel()) }
                queued.any { it.operationType == "delete" } ->
                    remoteHouseholdDataSource.deletePersonalCompletion(userId, entityId)
                // Gone locally means it was deleted after being queued, and that delete is queued too. Another
                // account's row is never uploaded here, so its change is dropped.
                else -> personalChoreDao.getCompletion(entityId, userId)
                    ?.let { remoteHouseholdDataSource.upsertPersonalCompletion(userId, it.asModel()) }
            }
            if (result is AppResult.Error && result.error != AppError.PERMISSION_DENIED) return result
            queued.forEach { pendingSyncOperationDao.delete(it.id) }
        }
        return null
    }

    private fun PendingSyncOperationEntity.isPersonal() =
        entityType == "personal_chore" || entityType == "personal_completion"

    // Personal changes have no household of their own, so they show on the current one's sync status, or a stuck
    // upload would read as everything synced. A household sync in the same run has already written it otherwise.
    private suspend fun recordPersonalSyncState(
        userId: String,
        attempted: Boolean,
        householdSynced: Boolean,
        error: AppResult.Error?,
    ) {
        if (error == null && (!attempted || householdSynced)) return
        val householdId = householdDao.getCurrentHouseholdForUser(userId)?.id ?: return
        val now = Clock.System.now()
        syncStateDao.upsert(
            SyncStateEntity(
                householdId = householdId,
                lastSyncedAt = now.takeIf { error == null },
                lastSyncAttemptAt = now,
                pendingOperations = pendingSyncOperationDao.getAll().size,
                lastErrorMessage = error?.error?.name,
            ),
        )
    }

    override suspend fun restoreHouseholdForUser(userId: String, waitForPersonalChores: Boolean): AppResult<Boolean> {
        val personalRestore = syncScope.launch { restorePersonalChores(userId) }
        return performanceMonitor.measure(PerformanceTraceName.HOUSEHOLD_RESTORE) {
            Timber.d("restoreHouseholdForUser: userId=$userId")
            when (val result = remoteHouseholdDataSource.fetchHouseholdSnapshot(userId)) {
                is AppResult.Error -> {
                    Timber.e("restoreHouseholdForUser: fetch failed - ${result.error}")
                    AppResult.Error(result.error, result.cause)
                }
                is AppResult.Success -> {
                    val snapshot = result.value
                    when {
                        snapshot == null -> AppResult.Success(false).also {
                            Timber.d("restoreHouseholdForUser: no remote snapshot found")
                        }
                        snapshot.members.none { it.userId == userId && it.removedAt == null } -> {
                            // Not an active member of the fetched household (removed, or left). Never
                            // applySnapshot here - the fetch returns an empty-members sentinel with a
                            // blank name/ownerUserId on PERMISSION_DENIED, and writing that into Room
                            // corrupts local state. Wipe local data if any is still present.
                            Timber.w(
                                "restoreHouseholdForUser: userId=$userId is not an active member of " +
                                    "household=${snapshot.household.id}",
                            )
                            val localHousehold = householdDao.getCurrentHouseholdForUser(userId)
                            // Until its first upload lands, a household created here isn't the one fetched: the
                            // user's remote pointer can still name one they were removed from.
                            if (localHousehold != null && !isFirstUploadPending(localHousehold.id)) {
                                database.clearHouseholdData()
                            }
                            AppResult.Success(false)
                        }
                        else -> applySnapshot(snapshot)
                    }
                }
            }
        }.also { if (waitForPersonalChores) personalRestore.join() }
    }

    private suspend fun isFirstUploadPending(householdId: String): Boolean =
        pendingSyncOperationDao.observeIsFirstUploadPending(householdId).first()

    // Not tied to the household, so it runs whatever the household restore found, and only a refresh waits for it; a
    // failure only leaves the local copy as it was.
    private suspend fun restorePersonalChores(userId: String) {
        when (val result = remoteHouseholdDataSource.fetchPersonalSnapshot(userId)) {
            is AppResult.Error -> Timber.w("restorePersonalChores: fetch failed - ${result.error}")
            is AppResult.Success -> {
                realtimeSyncApplier.applyPersonalChores(userId, result.value.chores)
                realtimeSyncApplier.applyPersonalCompletions(userId, result.value.completions)
            }
        }
    }

    private suspend fun applySnapshot(snapshot: HouseholdSnapshot): AppResult<Boolean> {
        householdDao.upsert(
            HouseholdEntity(
                id = snapshot.household.id,
                name = snapshot.household.name,
                ownerUserId = snapshot.household.ownerUserId,
                inviteCode = snapshot.household.inviteCode,
                createdAt = snapshot.household.createdAt,
            ),
        )
        // Same guard as RealtimeSyncApplier.applyMembers: a household with a pending member
        // operation queued skips the member upsert entirely, rather than risk this pulled
        // snapshot - which may predate that not-yet-pushed local change - clobbering it (e.g.
        // reverting a just-set removedAt back to null).
        val hasPendingMemberOps = pendingSyncOperationDao.getAll()
            .any { it.entityType == "member" && it.entityId == snapshot.household.id }
        if (!hasPendingMemberOps) {
            deduplicateMembers(snapshot.members).forEach { member ->
                memberDao.upsert(
                    MemberEntity(
                        id = member.id,
                        householdId = member.householdId,
                        userId = member.userId,
                        displayName = member.displayName,
                        role = member.role.name,
                        isCurrentUser = member.isCurrentUser,
                        email = member.email,
                        joinedViaInviteId = member.joinedViaInviteId,
                        removedAt = member.removedAt,
                    ),
                )
            }
        }
        val pendingChoreIds = pendingSyncOperationDao.getAll()
            .filter { it.entityType == "chore" }
            .map { it.entityId }
            .toSet()
        snapshot.chores.filterNot { it.id in pendingChoreIds }.forEach { chore ->
            choreDao.upsert(
                ChoreEntity(
                    id = chore.id,
                    householdId = chore.householdId,
                    name = chore.name,
                    isActive = chore.isActive,
                    createdAt = chore.createdAt,
                    deletedAt = chore.deletedAt,
                    frequencyDays = chore.frequencyDays,
                    category = chore.category.name,
                    createdByUserId = chore.createdByUserId,
                    rotationMemberIds = chore.rotationMemberIds,
                    rotationStartedAt = chore.rotationStartedAt,
                    scheduleWeekdays = chore.scheduleWeekdays,
                    scheduleMonthDay = chore.scheduleMonthDay,
                    groupName = chore.groupName,
                ),
            )
        }
        val pendingCompletionIds = pendingSyncOperationDao.getAll()
            .filter { it.entityType == "completion" }
            .map { it.entityId }
            .toSet()
        snapshot.completions.filterNot { it.id in pendingCompletionIds }.forEach { completion ->
            completionDao.upsert(
                CompletionEntity(
                    id = completion.id,
                    householdId = completion.householdId,
                    choreId = completion.choreId,
                    createdAt = completion.createdAt,
                    createdByUserId = completion.createdByUserId,
                    note = completion.note,
                ),
            )
            completionParticipantDao.deleteByCompletionId(completion.id)
            completionParticipantDao.insertAll(
                completion.participantMemberIds.map { memberId ->
                    CompletionParticipantEntity(
                        completionId = completion.id,
                        memberId = memberId,
                    )
                },
            )
        }
        snapshot.invites.forEach { invite ->
            inviteDao.upsert(
                InviteEntity(
                    id = invite.id,
                    householdId = invite.householdId,
                    code = invite.code,
                    createdAt = invite.createdAt,
                    consumedAt = invite.consumedAt,
                    targetMemberId = invite.targetMemberId,
                    consumedByMemberId = invite.consumedByMemberId,
                ),
            )
        }
        pruneStaleLocalRows(snapshot)
        Timber.d(
            "restoreHouseholdForUser: restored household=${snapshot.household.id} " +
                "members=${snapshot.members.size} chores=${snapshot.chores.size} completions=${snapshot.completions.size}",
        )
        return AppResult.Success(true)
    }

    @Suppress("CyclomaticComplexMethod")
    private suspend fun syncHousehold(
        householdId: String,
        operationIds: List<String>,
        operations: List<PendingSyncOperationEntity>,
        authenticatedUser: AppUser,
    ): AppResult.Error? {
        val now = Clock.System.now()
        // Derived from the caller's own member row, not households.ownerUserId: that field has no
        // real-time listener (observeRealtimeUpdates only watches members/completions/invites/
        // chores), so after a transfer it stays stale on both ends until the next full restore -
        // for the new owner that misroutes every household-level mutation (add/remove member,
        // rename) through performMemberSync below, which silently drops them. The member's own
        // `role` IS kept fresh by the real-time members listener, so it doesn't have that gap.
        val role = memberDao.findByUserId(householdId, authenticatedUser.id)?.role
        val isOwner = role == HouseholdRole.OWNER.name
        val isAdmin = role == HouseholdRole.ADMIN.name
        val writeJoinRole = operations.any {
            it.id in operationIds && it.entityType == "member" && it.operationType == "join"
        }
        val householdWriteFields = householdWriteFields(operations, operationIds.toSet())
        // Only completions changed on this device: an older local copy of the rest would bring back
        // ones deleted elsewhere and undo others' edits.
        val queuedCompletionIds = operations
            .filter { it.id in operationIds && it.entityType == "completion" && it.operationType != "delete" }
            .mapTo(mutableSetOf()) { it.entityId }
        val result = performRemoteSync(
            householdId = householdId,
            isOwner = isOwner,
            authenticatedUser = authenticatedUser,
            writeJoinRole = writeJoinRole,
            householdWriteFields = householdWriteFields,
            queuedCompletionIds = queuedCompletionIds,
        )
        if (result == null) {
            // buildSnapshot/buildMemberSync found no local household or member row to sync from -
            // these operations can never succeed from this state, so discard them instead of
            // leaving them queued forever and retried on every future sync with no way to
            // resolve and no error ever surfaced to the user.
            Timber.w(
                "syncHousehold: no local data to sync for household=$householdId - discarding " +
                    "${operationIds.size} orphaned pending operation(s)",
            )
            operationIds.forEach { pendingSyncOperationDao.delete(it) }
            return null
        }
        return when (result) {
            is AppResult.Error -> {
                Timber.e(
                    result.cause,
                    "syncPendingOperations: sync failed for household=$householdId - ${result.error}",
                )
                syncStateDao.upsert(
                    SyncStateEntity(
                        householdId = householdId,
                        lastSyncedAt = null,
                        lastSyncAttemptAt = now,
                        pendingOperations = operationIds.size,
                        lastErrorMessage = result.error.name,
                    ),
                )
                AppResult.Error(result.error, result.cause)
            }
            is AppResult.Success -> {
                Timber.d("syncPendingOperations: synced ${operationIds.size} operations for household=$householdId")
                val operationIdSet = operationIds.toSet()
                val uploadErrors = uploadQueuedChanges(
                    householdId = householdId,
                    operations = operations,
                    operationIds = operationIdSet,
                    isAdmin = isAdmin,
                    userId = authenticatedUser.id,
                )
                // Rules rejected these (e.g. a role changed while they were queued), so a retry can't
                // succeed, and while queued they'd keep the listener from correcting the local copy.
                val rejectedOperationIds = uploadErrors.filterValues { it == AppError.PERMISSION_DENIED }.keys
                val failedOperationIds = buildSet {
                    // Owner member removal rides the full snapshot. Admin removal and all chore
                    // changes use targeted writes below; completion deletes and invite consumption
                    // already have their own remote calls.
                    addAll(deleteRemoteCompletions(householdId, operations, operationIdSet))
                    addAll(consumeRemoteInvites(householdId, operations, operationIdSet))
                    addAll(uploadErrors.keys - rejectedOperationIds)
                }
                // Only operations that actually landed remotely are cleared from the queue -
                // anything that failed (e.g. a delete/consume Firestore rejected) stays pending
                // and is retried on the next sync, instead of being silently dropped.
                operationIds.filterNot { it in failedOperationIds }.forEach { pendingSyncOperationDao.delete(it) }
                val error = if (failedOperationIds.isEmpty()) null else AppError.SYNC_PARTIALLY_FAILED
                syncStateDao.upsert(
                    SyncStateEntity(
                        householdId = householdId,
                        lastSyncedAt = now,
                        lastSyncAttemptAt = now,
                        pendingOperations = failedOperationIds.size,
                        lastErrorMessage = error?.name,
                    ),
                )
                if (operations.any { it.id in operationIdSet && it.entityType == "member" }) {
                    resyncMembers(householdId, authenticatedUser.id)
                }
                if (rejectedOperationIds.isNotEmpty()) {
                    Timber.w("syncPendingOperations: dropped rejected uploads $rejectedOperationIds, re-pulling")
                    restoreHouseholdForUser(authenticatedUser.id)
                }
                if (operations.any { it.id in rejectedOperationIds && it.entityType == "request" }) {
                    resyncRequests(householdId)
                }
                error?.let { AppResult.Error(it) }
            }
        }
    }

    private suspend fun householdWriteFields(
        operations: List<PendingSyncOperationEntity>,
        operationIds: Set<String>,
    ): Set<String> {
        val queued = operations.filter { it.id in operationIds }
        if (queued.any { it.entityType == "household" && it.operationType == "upsert" }) {
            return setOf("id", "name", "ownerUserId", "inviteCode", "createdAt")
        }
        val fields = mutableSetOf<String>()
        if (queued.any { it.entityType == "household" && it.operationType == "rename" }) fields += "name"
        for (op in queued.filter { it.entityType == "invite" && it.operationType == "upsert" }) {
            if (inviteDao.findByCode(op.payload)?.let { it.targetMemberId == null } == true) {
                fields += "inviteCode"
            }
        }
        return fields
    }

    // applyMembers drops listener snapshots while a member op is queued, and Firestore doesn't resend unchanged
    // docs, so a departure or rejoin that landed during the push would stay invisible locally until a full restore.
    private suspend fun resyncMembers(householdId: String, userId: String) {
        when (val result = remoteHouseholdDataSource.fetchMembers(householdId, userId)) {
            is AppResult.Error -> Timber.w("resyncMembers: fetch failed for household=$householdId - ${result.error}")
            is AppResult.Success -> realtimeSyncApplier.applyMembers(householdId, userId, result.value)
        }
    }

    // The household restore doesn't include requests, and applyRequests skipped a rejected one while it was
    // queued, so without this a send that never landed, or a cancel that lost to a decline, stays wrong locally.
    private suspend fun resyncRequests(householdId: String) {
        when (val result = remoteHouseholdDataSource.fetchRequests(householdId)) {
            is AppResult.Error -> Timber.w("resyncRequests: fetch failed for household=$householdId - ${result.error}")
            is AppResult.Success -> realtimeSyncApplier.applyRequests(householdId, result.value)
        }
    }

    private suspend fun performRemoteSync(
        householdId: String,
        isOwner: Boolean,
        authenticatedUser: AppUser,
        writeJoinRole: Boolean,
        householdWriteFields: Set<String>,
        queuedCompletionIds: Set<String>,
    ): EmptyResult? = if (isOwner) {
        performOwnerSync(householdId, authenticatedUser, householdWriteFields, queuedCompletionIds)
    } else {
        performMemberSync(householdId, authenticatedUser, writeJoinRole, queuedCompletionIds)
    }

    private suspend fun performOwnerSync(
        householdId: String,
        authenticatedUser: AppUser,
        householdWriteFields: Set<String>,
        queuedCompletionIds: Set<String>,
    ): EmptyResult? {
        val snapshot = buildSnapshot(householdId, authenticatedUser.id, authenticatedUser.email, queuedCompletionIds)
            ?: return null
        return remoteHouseholdDataSource.upsertHouseholdSnapshot(
            snapshot.copy(householdWriteFields = householdWriteFields),
            authenticatedUser.id,
        )
    }

    private suspend fun performMemberSync(
        householdId: String,
        authenticatedUser: AppUser,
        writeJoinRole: Boolean,
        queuedCompletionIds: Set<String>,
    ): EmptyResult? {
        val (member, completions) = buildMemberSync(householdId, authenticatedUser.id, queuedCompletionIds)
            ?: return null
        return remoteHouseholdDataSource.upsertMemberSnapshot(
            householdId = householdId,
            member = member.copy(email = authenticatedUser.email),
            completions = completions,
            userId = authenticatedUser.id,
            writeRole = writeJoinRole,
        )
    }

    @Suppress("CyclomaticComplexMethod")
    private suspend fun uploadQueuedChanges(
        householdId: String,
        operations: List<PendingSyncOperationEntity>,
        operationIds: Set<String>,
        isAdmin: Boolean,
        userId: String,
    ): Map<String, AppError> {
        val errors = mutableMapOf<String, AppError>()
        for (op in operations.filter { it.id in operationIds }) {
            val result = when {
                op.entityType == "request" -> {
                    val requests = if (op.operationType == "send") {
                        choreRequestDao.getBatch(op.entityId)
                    } else {
                        listOfNotNull(choreRequestDao.getRequest(op.entityId))
                    }
                    if (requests.isEmpty()) {
                        AppResult.Success(Unit)
                    } else {
                        remoteHouseholdDataSource.upsertRequests(requests.map(ChoreRequestEntity::asRequestModel))
                    }
                }
                op.entityType == "chore" -> {
                    val chore = choreDao.getChore(op.entityId)
                    if (chore == null) {
                        AppResult.Error(AppError.CHORE_EDIT_FORBIDDEN)
                    } else {
                        remoteHouseholdDataSource.upsertChore(chore.asChoreModel())
                    }
                }
                isAdmin && op.entityType == "completion" && op.operationType != "delete" -> {
                    val completion = completionDao.getCompletion(op.entityId)
                    if (completion == null) {
                        AppResult.Error(AppError.COMPLETION_NOT_FOUND)
                    } else {
                        val participantIds = completionParticipantDao.getParticipants(householdId)
                            .filter { it.completionId == completion.id }
                            .map { it.memberId }
                        remoteHouseholdDataSource.upsertCompletion(
                            ChoreCompletion(
                                id = completion.id,
                                householdId = completion.householdId,
                                choreId = completion.choreId,
                                createdAt = completion.createdAt,
                                createdByUserId = completion.createdByUserId,
                                note = completion.note,
                                participantMemberIds = participantIds,
                            ),
                        )
                    }
                }
                isAdmin && op.entityType == "household" && op.operationType == "rename" ->
                    remoteHouseholdDataSource.updateHouseholdName(householdId, op.payload)
                isAdmin && op.entityType == "invite" && op.operationType == "upsert" -> {
                    val invite = inviteDao.findByCode(op.payload)
                    if (invite == null) {
                        AppResult.Error(AppError.INVITE_NOT_FOUND)
                    } else {
                        // Only this device's own queue reaches here, so whoever uploads it created it.
                        remoteHouseholdDataSource.upsertInvite(invite.asInviteModel(), createdByUserId = userId)
                    }
                }
                isAdmin && op.entityType == "member" && op.operationType == "upsert" -> {
                    val member = memberDao.getMembers(householdId).find { it.id == op.payload }
                    if (member == null || member.userId != null || member.removedAt != null) {
                        AppResult.Success(Unit)
                    } else {
                        remoteHouseholdDataSource.upsertPlaceholder(member.asMemberModel())
                    }
                }
                isAdmin && op.entityType == "member" && op.operationType == "delete" ->
                    remoteHouseholdDataSource.removeMember(householdId, op.payload)
                else -> continue
            }
            if (result is AppResult.Error) errors[op.id] = result.error
        }
        return errors
    }

    private fun ChoreEntity.asChoreModel(): Chore = Chore(
        id = id,
        householdId = householdId,
        name = name,
        isActive = isActive,
        createdAt = createdAt,
        deletedAt = deletedAt,
        frequencyDays = frequencyDays,
        category = runCatching { ChoreCategory.valueOf(category) }.getOrDefault(ChoreCategory.OTHER),
        createdByUserId = createdByUserId,
        rotationMemberIds = rotationMemberIds,
        rotationStartedAt = rotationStartedAt,
        scheduleWeekdays = scheduleWeekdays,
        scheduleMonthDay = scheduleMonthDay,
        groupName = groupName,
    )

    private fun InviteEntity.asInviteModel(): Invite = Invite(
        id = id,
        householdId = householdId,
        code = code,
        createdAt = createdAt,
        consumedAt = consumedAt,
        targetMemberId = targetMemberId,
        consumedByMemberId = consumedByMemberId,
    )

    private fun MemberEntity.asMemberModel(): HouseholdMember = HouseholdMember(
        id = id,
        householdId = householdId,
        userId = userId,
        displayName = displayName,
        role = runCatching { HouseholdRole.valueOf(role) }.getOrDefault(HouseholdRole.MEMBER),
        isCurrentUser = isCurrentUser,
        email = email,
        joinedViaInviteId = joinedViaInviteId,
        removedAt = removedAt,
    )

    private suspend fun ensureEmailSynced(userId: String, email: String) {
        val householdId = householdDao.getCurrentHouseholdForUser(userId)?.id ?: return
        val (member, _) = buildMemberSync(householdId, userId, completionIds = emptySet()) ?: return
        remoteHouseholdDataSource.upsertMemberSnapshot(
            householdId = householdId,
            member = member.copy(email = email),
            completions = emptyList(),
            userId = userId,
        )
        Timber.d("ensureEmailSynced: wrote email for userId=$userId")
    }

    private suspend fun deleteRemoteCompletions(
        householdId: String,
        operations: List<PendingSyncOperationEntity>,
        operationIdSet: Set<String>,
    ): Set<String> {
        val failedOperationIds = mutableSetOf<String>()
        operations
            .filter { it.id in operationIdSet && it.entityType == "completion" && it.operationType == "delete" }
            .forEach { op ->
                val result = remoteHouseholdDataSource.deleteCompletion(householdId, op.entityId)
                if (result is AppResult.Error) {
                    Timber.e(
                        "syncPendingOperations: remote completion delete failed for ${op.entityId} — ${result.error}",
                    )
                    failedOperationIds += op.id
                }
            }
        return failedOperationIds
    }

    override suspend fun ensureInviteLocal(code: String): EmptyResult {
        val result = remoteHouseholdDataSource.fetchInviteByCode(code)
        if (result is AppResult.Error) return result
        val invite = (result as AppResult.Success).value
        return if (invite == null) {
            AppResult.Error(AppError.INVITE_NOT_FOUND)
        } else {
            inviteDao.upsert(
                InviteEntity(
                    id = invite.id,
                    householdId = invite.householdId,
                    code = invite.code,
                    createdAt = invite.createdAt,
                    consumedAt = invite.consumedAt,
                    targetMemberId = invite.targetMemberId,
                    consumedByMemberId = invite.consumedByMemberId,
                ),
            )
            AppResult.Success(Unit)
        }
    }

    override suspend fun fetchOwnMemberId(householdId: String, userId: String): AppResult<String?> =
        remoteHouseholdDataSource.fetchOwnMemberId(householdId, userId)

    override suspend fun setMemberRole(householdId: String, memberDocId: String, role: String): EmptyResult =
        remoteHouseholdDataSource.setMemberRole(householdId, memberDocId, role)

    override suspend fun transferOwnership(
        householdId: String,
        newOwnerUserId: String,
        newOwnerMemberDocId: String,
        previousOwnerMemberDocId: String,
    ): EmptyResult = remoteHouseholdDataSource.transferOwnership(
        householdId = householdId,
        newOwnerUserId = newOwnerUserId,
        newOwnerMemberDocId = newOwnerMemberDocId,
        previousOwnerMemberDocId = previousOwnerMemberDocId,
    )

    override suspend fun leaveHousehold(householdId: String, selfMemberDocId: String): EmptyResult {
        return when (val result = remoteHouseholdDataSource.leaveHousehold(householdId, selfMemberDocId)) {
            is AppResult.Error -> result
            is AppResult.Success -> {
                // Same wipe-and-redirect path a removed member takes (PR #80): clearing the
                // tables makes observeHouseholdForUser emit null -> ObserveStartupDestinationUseCase
                // -> ONBOARDING.
                database.clearHouseholdData()
                AppResult.Success(Unit)
            }
        }
    }

    // syncScope, like syncPendingOperations: leaving the screen mid-call mustn't skip the local wipe
    // once the household may already be gone remotely. Under syncMutex, so a push already running
    // here lands before the delete, and the wipe clears the queue before the next one starts.
    override suspend fun deleteHousehold(householdId: String): EmptyResult = syncScope.async {
        syncMutex.withLock {
            when (val result = remoteHouseholdDataSource.deleteHousehold(householdId)) {
                is AppResult.Error -> result
                is AppResult.Success -> {
                    database.clearHouseholdData()
                    AppResult.Success(Unit)
                }
            }
        }
    }.await()

    // A row absent from the pulled snapshot might just not have synced yet, not actually be
    // deleted remotely - pruning it here would discard local data that a pending operation is
    // still waiting to push. member/invite pending operations are keyed by householdId (not
    // their own id - see enqueueOperation call sites), so those two are skipped as a whole
    // for a household with any pending operation of that type; completions are enqueued with
    // their own id as entityId, so those are excluded from pruning individually.
    private suspend fun pruneStaleLocalRows(snapshot: HouseholdSnapshot) {
        val householdId = snapshot.household.id
        val pendingOperations = pendingSyncOperationDao.getAll()

        val memberIds = snapshot.members.map { it.id }.toSet()
        val hasPendingMemberOps = pendingOperations.any { it.entityType == "member" && it.entityId == householdId }
        if (!hasPendingMemberOps) {
            memberDao.getMembers(householdId)
                .filter { it.id !in memberIds }
                .forEach { memberDao.deleteById(it.id) }
        }

        val inviteIds = snapshot.invites.map { it.id }.toSet()
        val hasPendingInviteOps = pendingOperations.any { it.entityType == "invite" && it.entityId == householdId }
        if (!hasPendingInviteOps) {
            inviteDao.getInvites(householdId)
                .filter { it.id !in inviteIds }
                .forEach { inviteDao.deleteById(it.id) }
        }

        val completionIds = snapshot.completions.map { it.id }.toSet()
        val pendingCompletionIds = pendingOperations
            .filter { it.entityType == "completion" }
            .map { it.entityId }
            .toSet()
        completionDao.getCompletions(householdId)
            .filter { it.id !in completionIds && it.id !in pendingCompletionIds }
            .forEach { completionDao.deleteById(it.id) }
    }

    private suspend fun consumeRemoteInvites(
        householdId: String,
        operations: List<PendingSyncOperationEntity>,
        operationIdSet: Set<String>,
    ): Set<String> {
        val failedOperationIds = mutableSetOf<String>()
        operations
            .filter { it.id in operationIdSet && it.entityType == "invite" && it.operationType == "consumed" }
            .forEach { op ->
                val invite = inviteDao.getInvites(householdId).find { it.id == op.payload } ?: return@forEach
                val consumedAt = invite.consumedAt ?: return@forEach
                val consumedByMemberId = invite.consumedByMemberId ?: return@forEach
                val result = remoteHouseholdDataSource.markInviteConsumed(
                    householdId,
                    op.payload,
                    consumedAt,
                    consumedByMemberId,
                )
                if (result is AppResult.Error) {
                    Timber.e(
                        "syncPendingOperations: remote invite consumed failed for ${op.payload} — ${result.error}",
                    )
                    failedOperationIds += op.id
                }
            }
        return failedOperationIds
    }

    private suspend fun resolveHouseholdId(
        operation: PendingSyncOperationEntity,
    ): String? = when (operation.entityType) {
        "household", "member", "invite" -> operation.entityId
        "request" -> operation.payload
        "chore" -> choreDao.getChore(operation.entityId)?.householdId
        "completion" -> if (operation.operationType == "delete") {
            operation.payload.takeIf { it.isNotBlank() }
        } else {
            completionDao.getCompletion(operation.entityId)?.householdId
        }
        else -> null
    }

    private suspend fun buildSnapshot(
        householdId: String,
        currentUserId: String,
        currentUserEmail: String?,
        completionIds: Set<String>,
    ): HouseholdSnapshot? {
        val household = householdDao.getHousehold(householdId) ?: return null
        val participants = completionParticipantDao.getParticipants(householdId)
        val members = memberDao.getMembers(householdId).map { member ->
            HouseholdMember(
                id = member.id,
                householdId = member.householdId,
                userId = member.userId,
                displayName = member.displayName,
                role = runCatching { HouseholdRole.valueOf(member.role) }.getOrDefault(HouseholdRole.MEMBER),
                isCurrentUser = member.isCurrentUser,
                email = if (member.userId == currentUserId) currentUserEmail else member.email,
                joinedViaInviteId = member.joinedViaInviteId,
                // Load-bearing: the owner's full-snapshot push writes active = removedAt == null
                // for every member on every sync - dropping this here would silently re-activate
                // a removed member on the next unrelated owner sync.
                removedAt = member.removedAt,
            )
        }
        val completions = completionDao.getCompletions(householdId)
            .filter { it.id in completionIds }
            .map { completion ->
                ChoreCompletion(
                    id = completion.id,
                    householdId = completion.householdId,
                    choreId = completion.choreId,
                    createdAt = completion.createdAt,
                    createdByUserId = completion.createdByUserId,
                    note = completion.note,
                    participantMemberIds = participants
                        .filter { it.completionId == completion.id }
                        .map { it.memberId },
                )
            }
        return HouseholdSnapshot(
            household = Household(
                id = household.id,
                name = household.name,
                ownerUserId = household.ownerUserId,
                inviteCode = household.inviteCode,
                createdAt = household.createdAt,
            ),
            members = members,
            chores = choreDao.getChores(householdId).map { chore ->
                Chore(
                    id = chore.id,
                    householdId = chore.householdId,
                    name = chore.name,
                    isActive = chore.isActive,
                    createdAt = chore.createdAt,
                    deletedAt = chore.deletedAt,
                    frequencyDays = chore.frequencyDays,
                    category = runCatching { ChoreCategory.valueOf(chore.category) }.getOrDefault(ChoreCategory.OTHER),
                    createdByUserId = chore.createdByUserId,
                    rotationMemberIds = chore.rotationMemberIds,
                    rotationStartedAt = chore.rotationStartedAt,
                    scheduleWeekdays = chore.scheduleWeekdays,
                    scheduleMonthDay = chore.scheduleMonthDay,
                    groupName = chore.groupName,
                )
            },
            completions = completions,
            invites = inviteDao.getInvites(householdId).map { invite ->
                Invite(
                    id = invite.id,
                    householdId = invite.householdId,
                    code = invite.code,
                    createdAt = invite.createdAt,
                    consumedAt = invite.consumedAt,
                    targetMemberId = invite.targetMemberId,
                    consumedByMemberId = invite.consumedByMemberId,
                )
            },
        )
    }

    private suspend fun buildMemberSync(
        householdId: String,
        userId: String,
        completionIds: Set<String>,
    ): Pair<HouseholdMember, List<ChoreCompletion>>? {
        val memberEntity = memberDao.findByUserId(householdId, userId) ?: return null
        val participants = completionParticipantDao.getParticipants(householdId)
        val ownCompletions = completionDao.getCompletions(householdId)
            .filter { it.createdByUserId == userId && it.id in completionIds }
            .map { completion ->
                ChoreCompletion(
                    id = completion.id,
                    householdId = completion.householdId,
                    choreId = completion.choreId,
                    createdAt = completion.createdAt,
                    createdByUserId = completion.createdByUserId,
                    note = completion.note,
                    participantMemberIds = participants
                        .filter { it.completionId == completion.id }
                        .map { it.memberId },
                )
            }
        val member = HouseholdMember(
            id = memberEntity.id,
            householdId = memberEntity.householdId,
            userId = memberEntity.userId,
            displayName = memberEntity.displayName,
            role = runCatching { HouseholdRole.valueOf(memberEntity.role) }.getOrDefault(HouseholdRole.MEMBER),
            isCurrentUser = memberEntity.isCurrentUser,
            joinedViaInviteId = memberEntity.joinedViaInviteId,
            removedAt = memberEntity.removedAt,
        )
        return member to ownCompletions
    }
}
