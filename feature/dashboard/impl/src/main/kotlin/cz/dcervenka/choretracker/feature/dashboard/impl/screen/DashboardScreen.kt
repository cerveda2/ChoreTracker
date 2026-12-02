package cz.dcervenka.choretracker.feature.dashboard.impl.screen

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import cz.dcervenka.choretracker.core.common.performance.PerformanceTraceName
import cz.dcervenka.choretracker.core.design.ChoreTrackerTheme
import cz.dcervenka.choretracker.core.design.LocalMemberPalette
import cz.dcervenka.choretracker.core.design.LocalSpacing
import cz.dcervenka.choretracker.core.design.PreviewData
import cz.dcervenka.choretracker.core.design.R
import cz.dcervenka.choretracker.core.design.components.BalanceCard
import cz.dcervenka.choretracker.core.design.components.ChoreLargeTopBar
import cz.dcervenka.choretracker.core.design.components.ChoreScaffold
import cz.dcervenka.choretracker.core.design.components.EmptyState
import cz.dcervenka.choretracker.core.design.components.ExtendedFabReservedHeight
import cz.dcervenka.choretracker.core.design.components.ExtendedLogFab
import cz.dcervenka.choretracker.core.design.components.ListGroup
import cz.dcervenka.choretracker.core.design.components.LoadingState
import cz.dcervenka.choretracker.core.design.components.LogCompletionSheet
import cz.dcervenka.choretracker.core.design.components.MemberAvatar
import cz.dcervenka.choretracker.core.design.components.NotificationsOffBanner
import cz.dcervenka.choretracker.core.design.components.OutOfTurnDialog
import cz.dcervenka.choretracker.core.design.components.PrimaryButton
import cz.dcervenka.choretracker.core.design.components.TopLevelBottomBarSpacer
import cz.dcervenka.choretracker.core.design.performance.TrackScreenLoad
import cz.dcervenka.choretracker.core.design.rememberSaveableStringList
import cz.dcervenka.choretracker.core.design.toStringRes
import cz.dcervenka.choretracker.core.formatters.formatInstantForLocale
import cz.dcervenka.choretracker.core.model.error.AppError
import cz.dcervenka.choretracker.core.model.stats.ChoreStatus
import cz.dcervenka.choretracker.feature.dashboard.impl.contract.DashboardUiIntent
import cz.dcervenka.choretracker.feature.dashboard.impl.contract.DashboardUiState
import cz.dcervenka.choretracker.feature.dashboard.impl.contract.SyncStatus
import cz.dcervenka.choretracker.feature.dashboard.impl.viewmodel.UndoEvent
import kotlinx.coroutines.flow.Flow
import kotlin.time.Clock

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    uiState: DashboardUiState,
    onIntent: (DashboardUiIntent) -> Unit,
    undoEvents: Flow<UndoEvent>,
    errorEvents: Flow<AppError>,
    onLogChore: () -> Unit,
    onSeeAllCompletions: () -> Unit,
    onOpenCompletion: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenChores: () -> Unit,
    onEditChore: (String) -> Unit,
    onInvite: () -> Unit,
    notificationPromptSettled: Boolean,
) {
    val spacing = LocalSpacing.current
    TrackScreenLoad(PerformanceTraceName.HOME_LOAD, isLoading = uiState.snapshot == null)
    val snackbarHostState = remember { SnackbarHostState() }
    val undoLabel = stringResource(R.string.common_undo)
    val loggedMessage = stringResource(R.string.dashboard_logged_snackbar)
    val resources = LocalResources.current
    val context = LocalContext.current
    // Not before the first-run permission prompt is answered, so it isn't announced as "off" yet.
    // Re-read on resume: the banner's action leaves for the system settings screen and comes back.
    if (notificationPromptSettled && !LocalInspectionMode.current) {
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
            val notificationManager = NotificationManagerCompat.from(context)
            // A blocked channel (e.g. only "Household invites") silences that feature just the same.
            val enabled = notificationManager.areNotificationsEnabled() &&
                notificationManager.notificationChannelsCompat.none {
                    it.importance == NotificationManagerCompat.IMPORTANCE_NONE
                }
            onIntent(DashboardUiIntent.SystemNotificationsChanged(enabled))
        }
    }
    if (!LocalInspectionMode.current) {
        ReportNetworkAvailability { available -> onIntent(DashboardUiIntent.NetworkAvailabilityChanged(available)) }
    }

    LaunchedEffect(undoEvents) {
        undoEvents.collect { event ->
            val result = snackbarHostState.showSnackbar(
                message = loggedMessage.format(event.choreName),
                actionLabel = undoLabel,
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                onIntent(DashboardUiIntent.DeleteCompletion(event.completionId))
            }
        }
    }

    LaunchedEffect(errorEvents) {
        errorEvents.collect { error ->
            snackbarHostState.showSnackbar(resources.getString(error.toStringRes()))
        }
    }

    var selectedChoreId by rememberSaveable { mutableStateOf<String?>(null) }
    var showSyncStatus by rememberSaveable { mutableStateOf(false) }
    var selectedNote by rememberSaveable { mutableStateOf("") }
    val selectedMembers = rememberSaveableStringList()
    val currentMemberIndex = uiState.members.indexOfFirst { it.isCurrentUser }
    val currentUserId = uiState.members.getOrNull(currentMemberIndex)?.id
    val openLogSheet: (String) -> Unit = { choreId ->
        selectedChoreId = choreId
        selectedMembers.clear()
        if (currentUserId != null) selectedMembers.add(currentUserId)
        selectedNote = ""
    }
    var outOfTurnChoreId by rememberSaveable { mutableStateOf<String?>(null) }
    val logNow: (String) -> Unit = { choreId ->
        val household = uiState.snapshot?.household
        if (currentUserId != null && household != null) {
            onIntent(
                DashboardUiIntent.LogCompletion(
                    householdId = household.id,
                    choreId = choreId,
                    participantIds = listOf(currentUserId),
                    note = null,
                    completedAt = null,
                ),
            )
        } else {
            openLogSheet(choreId)
        }
    }
    val quickLog: (String) -> Unit = { choreId ->
        val turn = uiState.snapshot?.staleChores?.find { it.choreId == choreId }?.turn
        if (turn != null && !turn.isCurrentUser) outOfTurnChoreId = choreId else logNow(choreId)
    }
    val snapshot = uiState.snapshot

    if (snapshot == null) {
        LoadingState(message = stringResource(R.string.dashboard_loading))
    } else {
        val categoryByChoreId = snapshot.activeChores.associate { it.id to it.category }
        val personalChoreIds = snapshot.activeChores.filter { it.isPersonal }.mapTo(mutableSetOf()) { it.id }
        val groupByChoreId = snapshot.activeChores.mapNotNull { chore -> chore.groupName?.let { chore.id to it } }.toMap()
        val overdueItems = snapshot.staleChores.filter { it.status == ChoreStatus.NEEDS_ATTENTION }
        val dueSoonItems = snapshot.staleChores.filter {
            it.status == ChoreStatus.SOON || it.status == ChoreStatus.NEVER
        }
        val highlightedCompletions = uiState.allCompletions.take(3)
        val memberIndexById = uiState.members.withIndex().associate { (index, member) -> member.id to index }
        val syncState = uiState.syncState
        // Today's date, not a live clock - fixing it at first composition avoids reformatting
        // (a fresh SimpleDateFormat per formatInstantForLocale call) on every unrelated
        // recomposition of this screen.
        val locale = LocalConfiguration.current.locales[0]
        val todayLabel = remember(locale) { formatInstantForLocale(Clock.System.now(), "EEEEdMMMM", locale) }

        ChoreScaffold(
            snackbarHostState = snackbarHostState,
            topBar = {
                ChoreLargeTopBar(
                    title = snapshot.household.name,
                    subtitle = todayLabel,
                    actions = {
                        uiState.syncStatus?.let { status ->
                            SyncStatusChip(status = status, onClick = { showSyncStatus = true })
                        }
                        if (currentMemberIndex >= 0) {
                            val currentMember = uiState.members[currentMemberIndex]
                            val openSettingsLabel = stringResource(R.string.dashboard_open_settings)
                            MemberAvatar(
                                initial = currentMember.displayName.take(1),
                                color = LocalMemberPalette.current.color(currentMemberIndex),
                                size = 36.dp,
                                modifier = Modifier
                                    .padding(end = spacing.small)
                                    .clickable(onClickLabel = openSettingsLabel, onClick = onOpenSettings),
                            )
                        }
                    },
                )
            },
            floatingActionButton = {
                ExtendedLogFab(text = stringResource(R.string.dashboard_log), onClick = onLogChore)
            },
            bottomBar = { TopLevelBottomBarSpacer() },
        ) { innerPadding ->
            PullToRefreshBox(
                isRefreshing = uiState.isRefreshing,
                onRefresh = { onIntent(DashboardUiIntent.Refresh) },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding()),
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = spacing.large,
                        top = spacing.large,
                        end = spacing.large,
                        // The FAB floats above TopLevelBottomBarHeight's spacer, not within it -
                        // ExtendedFabReservedHeight keeps the last row (and the FAB itself) clear
                        // of each other rather than overlapping.
                        bottom = innerPadding.calculateBottomPadding() + ExtendedFabReservedHeight + spacing.large,
                    ),
                    verticalArrangement = Arrangement.spacedBy(spacing.large),
                ) {
                    if (uiState.syncStatus == SyncStatus.NOT_SYNCED && syncState != null) {
                        item {
                            RemoteSyncBanner(
                                syncState = syncState,
                                onRetrySync = { onIntent(DashboardUiIntent.RetrySync) },
                            )
                        }
                    }
                    if (uiState.showNotificationsBanner) {
                        item {
                            NotificationsOffBanner(
                                onTurnOn = {
                                    try {
                                        context.startActivity(
                                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                                        )
                                    } catch (ignored: ActivityNotFoundException) {
                                        context.startActivity(
                                            Intent(
                                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.fromParts("package", context.packageName, null),
                                            ),
                                        )
                                    }
                                },
                                onDismiss = { onIntent(DashboardUiIntent.DismissNotificationsBanner) },
                            )
                        }
                    }
                    uiState.gettingStarted?.let { steps ->
                        item {
                            GettingStartedSection(
                                steps = steps,
                                onAddChores = onOpenChores,
                                onInvite = onInvite,
                                onLogChore = onLogChore,
                                onDismiss = { onIntent(DashboardUiIntent.DismissGettingStarted) },
                            )
                        }
                    }
                    if (uiState.requests.askedOfMe.isNotEmpty()) {
                        item {
                            AskedOfYouSection(
                                items = uiState.requests.askedOfMe,
                                onDone = quickLog,
                                onOpenSheet = openLogSheet,
                                onDecline = { onIntent(DashboardUiIntent.DeclineRequest(it)) },
                            )
                        }
                    }
                    item {
                        BalanceCard(balance = snapshot.balance, members = uiState.members)
                    }
                    if (snapshot.activeChores.isEmpty()) {
                        // Getting started's first step already leads to adding chores.
                        if (uiState.gettingStarted == null) {
                            item {
                                ListGroup {
                                    Column(
                                        modifier = Modifier.padding(spacing.medium),
                                        verticalArrangement = Arrangement.spacedBy(spacing.medium),
                                    ) {
                                        EmptyState(
                                            title = stringResource(R.string.dashboard_home_empty_title),
                                            message = stringResource(R.string.dashboard_home_empty_message),
                                        )
                                        PrimaryButton(
                                            text = stringResource(R.string.dashboard_add_first_chore),
                                            onClick = onOpenChores,
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        item {
                            OverdueSection(
                                items = overdueItems,
                                categoryByChoreId = categoryByChoreId,
                                onQuickLog = quickLog,
                                onOpenSheet = openLogSheet,
                                nudges = uiState.nudges,
                                onRemind = { onIntent(DashboardUiIntent.Remind(it)) },
                                personalChoreIds = personalChoreIds,
                                groupByChoreId = groupByChoreId,
                            )
                        }
                        item {
                            DueSoonSection(
                                items = dueSoonItems,
                                categoryByChoreId = categoryByChoreId,
                                onQuickLog = quickLog,
                                onOpenSheet = openLogSheet,
                                nudges = uiState.nudges,
                                onRemind = { onIntent(DashboardUiIntent.Remind(it)) },
                                personalChoreIds = personalChoreIds,
                                groupByChoreId = groupByChoreId,
                            )
                        }
                    }
                    if (uiState.requests.waitingOn.isNotEmpty()) {
                        item {
                            WaitingOnSection(
                                items = uiState.requests.waitingOn,
                                onCancel = { onIntent(DashboardUiIntent.CancelRequest(it)) },
                            )
                        }
                    }
                    item {
                        RecentActivitySection(
                            completions = highlightedCompletions,
                            hasMore = uiState.allCompletions.size > highlightedCompletions.size,
                            memberIndexById = memberIndexById,
                            onSeeAll = onSeeAllCompletions,
                            onOpenCompletion = onOpenCompletion,
                        )
                    }
                }
            }
        }
    }

    val outOfTurnId = outOfTurnChoreId
    val outOfTurn = outOfTurnId?.let { id -> snapshot?.staleChores?.find { it.choreId == id }?.turn }
    if (outOfTurnId != null && outOfTurn != null) {
        OutOfTurnDialog(
            turn = outOfTurn,
            onConfirm = {
                logNow(outOfTurnId)
                outOfTurnChoreId = null
            },
            onDismiss = { outOfTurnChoreId = null },
        )
    }

    val choreId = selectedChoreId
    if (choreId != null && snapshot != null) {
        val selectedChore = snapshot.activeChores.find { it.id == choreId }
        if (selectedChore != null) {
            val staleness = snapshot.staleChores.find { it.choreId == choreId }
            LogCompletionSheet(
                choreName = selectedChore.name,
                category = selectedChore.category,
                schedule = selectedChore.schedule,
                daysSinceLastCompletion = staleness?.daysSinceLastCompletion,
                members = uiState.members,
                personal = selectedChore.isPersonal,
                selectedMemberIds = selectedMembers,
                note = selectedNote,
                onNoteChange = { selectedNote = it },
                onDismiss = { selectedChoreId = null },
                onEditChore = {
                    selectedChoreId = null
                    onEditChore(choreId)
                },
                onConfirm = { completedAt ->
                    onIntent(
                        DashboardUiIntent.LogCompletion(
                            householdId = snapshot.household.id,
                            choreId = choreId,
                            participantIds = selectedMembers.toList(),
                            note = selectedNote,
                            completedAt = completedAt,
                        ),
                    )
                    selectedChoreId = null
                },
            )
        }

        val syncStatus = uiState.syncStatus
        if (showSyncStatus && syncStatus != null) {
            SyncStatusSheet(
                status = syncStatus,
                syncState = uiState.syncState,
                onRetry = {
                    onIntent(DashboardUiIntent.RetrySync)
                    showSyncStatus = false
                },
                onDismiss = { showSyncStatus = false },
            )
        }
    }
}

@Preview(showBackground = true, heightDp = 1400)
@Composable
private fun DashboardScreenPreview() {
    ChoreTrackerTheme {
        DashboardScreen(
            uiState = DashboardUiState(
                snapshot = PreviewData.dashboardSnapshot,
                members = PreviewData.members,
                allCompletions = PreviewData.dashboardSnapshot.recentCompletions,
                syncStatus = SyncStatus.SYNCED,
            ),
            onIntent = {},
            undoEvents = kotlinx.coroutines.flow.emptyFlow(),
            errorEvents = kotlinx.coroutines.flow.emptyFlow(),
            onLogChore = {},
            onSeeAllCompletions = {},
            onOpenCompletion = {},
            onOpenSettings = {},
            onOpenChores = {},
            onEditChore = {},
            onInvite = {},
            notificationPromptSettled = true,
        )
    }
}
