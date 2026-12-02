package cz.dcervenka.choretracker.feature.dashboard.impl.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import cz.dcervenka.choretracker.core.design.LocalSpacing
import cz.dcervenka.choretracker.core.design.R
import cz.dcervenka.choretracker.core.design.components.ChoreListRow
import cz.dcervenka.choretracker.core.design.components.IconCircle
import cz.dcervenka.choretracker.core.design.components.ListGroup
import cz.dcervenka.choretracker.core.design.components.SectionHeader
import cz.dcervenka.choretracker.feature.dashboard.impl.contract.GettingStarted

@Composable
internal fun GettingStartedSection(
    steps: GettingStarted,
    onAddChores: () -> Unit,
    onInvite: () -> Unit,
    onLogChore: () -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = LocalSpacing.current
    Column(verticalArrangement = Arrangement.spacedBy(spacing.small)) {
        SectionHeader(
            title = stringResource(R.string.dashboard_getting_started),
            trailing = {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.dashboard_getting_started_hide),
                    )
                }
            },
        )
        ListGroup {
            GettingStartedStep(
                icon = Icons.Outlined.Checklist,
                title = stringResource(R.string.dashboard_getting_started_chores_title),
                subtitle = stringResource(R.string.dashboard_getting_started_chores_message),
                done = steps.hasChores,
                onClick = onAddChores,
            )
            HorizontalDivider(modifier = Modifier.padding(horizontal = spacing.medium))
            GettingStartedStep(
                icon = Icons.Outlined.PersonAdd,
                title = stringResource(R.string.dashboard_getting_started_invite_title),
                subtitle = stringResource(R.string.dashboard_getting_started_invite_message),
                done = steps.hasOtherMembers,
                onClick = onInvite,
            )
            HorizontalDivider(modifier = Modifier.padding(horizontal = spacing.medium))
            GettingStartedStep(
                icon = Icons.Outlined.TaskAlt,
                title = stringResource(R.string.dashboard_getting_started_log_title),
                subtitle = stringResource(R.string.dashboard_getting_started_log_message),
                done = steps.hasLogged,
                // There's nothing to log until there's a chore.
                onClick = onLogChore.takeIf { steps.hasChores },
            )
        }
    }
}

@Composable
private fun GettingStartedStep(
    icon: ImageVector,
    title: String,
    subtitle: String,
    done: Boolean,
    onClick: (() -> Unit)?,
) {
    val doneLabel = stringResource(R.string.dashboard_getting_started_done)
    ChoreListRow(
        modifier = if (done) Modifier.semantics { stateDescription = doneLabel } else Modifier,
        leading = {
            if (done) {
                IconCircle(
                    icon = Icons.Outlined.Check,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            } else {
                IconCircle(icon = icon)
            }
        },
        title = title,
        subtitle = subtitle,
        onClick = onClick.takeUnless { done },
    )
}
