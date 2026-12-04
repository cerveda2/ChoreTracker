package cz.dcervenka.choretracker.feature.dashboard.impl.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cz.dcervenka.choretracker.core.design.LocalSpacing
import cz.dcervenka.choretracker.core.design.R
import cz.dcervenka.choretracker.core.design.components.ChoreGroupLabel
import cz.dcervenka.choretracker.core.design.components.ChoreListRow
import cz.dcervenka.choretracker.core.design.components.CountBadge
import cz.dcervenka.choretracker.core.design.components.DoneButton
import cz.dcervenka.choretracker.core.design.components.IconCircle
import cz.dcervenka.choretracker.core.design.components.ListGroup
import cz.dcervenka.choretracker.core.design.components.PersonalChoreLabel
import cz.dcervenka.choretracker.core.design.components.SectionHeader
import cz.dcervenka.choretracker.core.design.components.choreScheduleLabel
import cz.dcervenka.choretracker.core.design.components.choreTurnLabel
import cz.dcervenka.choretracker.core.design.toIcon
import cz.dcervenka.choretracker.core.model.chore.ChoreCategory
import cz.dcervenka.choretracker.core.model.stats.ChoreStaleness
import cz.dcervenka.choretracker.feature.dashboard.impl.contract.Nudge

@Composable
internal fun OverdueSection(
    items: List<ChoreStaleness>,
    categoryByChoreId: Map<String, ChoreCategory>,
    onQuickLog: (String) -> Unit,
    onOpenSheet: (String) -> Unit,
    nudges: Map<String, Nudge>,
    onRemind: (String) -> Unit,
    personalChoreIds: Set<String>,
    groupByChoreId: Map<String, String>,
) {
    if (items.isEmpty()) return
    val spacing = LocalSpacing.current
    Column(verticalArrangement = Arrangement.spacedBy(spacing.small)) {
        SectionHeader(
            title = stringResource(R.string.dashboard_overdue),
            trailing = { CountBadge(count = items.size) },
        )
        ListGroup {
            items.forEachIndexed { index, stale ->
                if (index > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = spacing.medium))
                ChoreListRow(
                    leading = {
                        IconCircle(icon = (categoryByChoreId[stale.choreId] ?: ChoreCategory.OTHER).toIcon())
                    },
                    title = stale.choreName,
                    subtitle = overdueSubtitle(stale),
                    subtitleColor = MaterialTheme.colorScheme.tertiary,
                    trailing = {
                        DoneButton(
                            filled = true,
                            onClick = { onQuickLog(stale.choreId) },
                            onLongClick = { onOpenSheet(stale.choreId) },
                            contentDescription = stringResource(R.string.common_mark_done, stale.choreName),
                        )
                    },
                    onClick = { onOpenSheet(stale.choreId) },
                    onLongClick = { onOpenSheet(stale.choreId) },
                    belowSubtitle = staleRowLabels(
                        personal = stale.choreId in personalChoreIds,
                        groupName = groupByChoreId[stale.choreId],
                        nudge = nudges[stale.choreId],
                        onRemind = { onRemind(stale.choreId) },
                    ),
                )
            }
        }
    }
}

@Composable
private fun overdueSubtitle(stale: ChoreStaleness): String {
    val sinceLast = stale.daysSinceLastCompletion?.let { days ->
        pluralStringResource(R.plurals.dashboard_days_since_last, days, days)
    }
    val frequency = stale.schedule?.let { choreScheduleLabel(it) }
    val turn = stale.turn?.let { choreTurnLabel(it) }
    return listOfNotNull(turn, sinceLast, frequency).joinToString(" · ")
}

@Composable
internal fun DueSoonSection(
    items: List<ChoreStaleness>,
    categoryByChoreId: Map<String, ChoreCategory>,
    onQuickLog: (String) -> Unit,
    onOpenSheet: (String) -> Unit,
    nudges: Map<String, Nudge>,
    onRemind: (String) -> Unit,
    personalChoreIds: Set<String>,
    groupByChoreId: Map<String, String>,
) {
    if (items.isEmpty()) return
    val spacing = LocalSpacing.current
    Column(verticalArrangement = Arrangement.spacedBy(spacing.small)) {
        SectionHeader(title = stringResource(R.string.dashboard_due_soon))
        ListGroup {
            items.forEachIndexed { index, stale ->
                if (index > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = spacing.medium))
                ChoreListRow(
                    leading = {
                        IconCircle(icon = (categoryByChoreId[stale.choreId] ?: ChoreCategory.OTHER).toIcon())
                    },
                    title = stale.choreName,
                    subtitle = dueSoonSubtitle(stale),
                    subtitleColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    trailing = {
                        DoneButton(
                            filled = false,
                            onClick = { onQuickLog(stale.choreId) },
                            onLongClick = { onOpenSheet(stale.choreId) },
                            contentDescription = stringResource(R.string.common_mark_done, stale.choreName),
                        )
                    },
                    onClick = { onOpenSheet(stale.choreId) },
                    onLongClick = { onOpenSheet(stale.choreId) },
                    belowSubtitle = staleRowLabels(
                        personal = stale.choreId in personalChoreIds,
                        groupName = groupByChoreId[stale.choreId],
                        nudge = nudges[stale.choreId],
                        onRemind = { onRemind(stale.choreId) },
                    ),
                )
            }
        }
    }
}

@Composable
private fun dueSoonSubtitle(stale: ChoreStaleness): String {
    val turn = stale.turn?.let { choreTurnLabel(it) }
    val dueLabel = stale.dueInDays?.let { days ->
        pluralStringResource(R.plurals.dashboard_due_in_days, days.coerceAtLeast(0), days.coerceAtLeast(0))
    } ?: return listOfNotNull(stringResource(R.string.dashboard_not_done_yet), turn).joinToString(" · ")
    // Whose turn it is matters more than who did it last when the chore rotates.
    val lastByLabel = turn ?: stale.lastCompletedByNames.firstOrNull()?.let { name ->
        stringResource(R.string.dashboard_did_it_last, name)
    }
    return listOfNotNull(dueLabel, lastByLabel).joinToString(" · ")
}

// Personal chores can't be grouped or rotate, so "Only you" never shares a row with the others.
private fun staleRowLabels(
    personal: Boolean,
    groupName: String?,
    nudge: Nudge?,
    onRemind: () -> Unit,
): (@Composable () -> Unit)? {
    if (!personal && groupName == null && nudge == null) return null
    return {
        Column {
            if (personal) PersonalChoreLabel()
            groupName?.let { ChoreGroupLabel(groupName = it) }
            nudge?.let { NudgeAction(nudge = it, onRemind = onRemind) }
        }
    }
}

@Composable
private fun NudgeAction(nudge: Nudge, onRemind: () -> Unit) {
    if (nudge.alreadyAsked) {
        Text(
            text = stringResource(R.string.dashboard_reminded, nudge.memberName),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        TextButton(onClick = onRemind, contentPadding = PaddingValues(0.dp)) {
            Text(stringResource(R.string.dashboard_remind, nudge.memberName))
        }
    }
}
