package cz.dcervenka.choretracker.feature.chores.impl.screen

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import cz.dcervenka.choretracker.core.design.LocalSpacing
import cz.dcervenka.choretracker.core.design.R
import cz.dcervenka.choretracker.core.design.components.ChoreListRow
import cz.dcervenka.choretracker.core.design.components.IconCircle
import cz.dcervenka.choretracker.core.design.components.ListGroup
import cz.dcervenka.choretracker.core.design.components.PrimaryButton
import cz.dcervenka.choretracker.core.design.components.SectionHeader
import cz.dcervenka.choretracker.core.design.components.choreScheduleLabel
import cz.dcervenka.choretracker.core.design.rememberSaveableStringList
import cz.dcervenka.choretracker.core.design.toIcon
import cz.dcervenka.choretracker.core.model.chore.ChoreCategory
import cz.dcervenka.choretracker.core.model.chore.ChoreSchedule
import cz.dcervenka.choretracker.feature.chores.impl.contract.StarterChore

private class StarterChoreOption(@StringRes val name: Int, val category: ChoreCategory, val everyDays: Int)

private val starterChoreOptions = listOf(
    StarterChoreOption(R.string.chore_suggestion_dishes, ChoreCategory.COOKING, everyDays = 1),
    StarterChoreOption(R.string.chore_suggestion_trash, ChoreCategory.CLEANING, everyDays = 3),
    StarterChoreOption(R.string.chore_suggestion_vacuuming, ChoreCategory.CLEANING, everyDays = 7),
    StarterChoreOption(R.string.chore_suggestion_bathroom, ChoreCategory.CLEANING, everyDays = 7),
    StarterChoreOption(R.string.chore_suggestion_laundry, ChoreCategory.CLEANING, everyDays = 7),
    StarterChoreOption(R.string.chore_suggestion_groceries, ChoreCategory.SHOPPING, everyDays = 7),
    StarterChoreOption(R.string.chore_suggestion_water_plants, ChoreCategory.OUTDOOR, everyDays = 7),
    StarterChoreOption(R.string.chore_suggestion_mopping, ChoreCategory.CLEANING, everyDays = 14),
    StarterChoreOption(R.string.chore_suggestion_dusting, ChoreCategory.CLEANING, everyDays = 14),
)

// Shown instead of the empty state while the household has no chores at all.
@Composable
internal fun StarterChoresSection(
    onAdd: (List<StarterChore>) -> Unit,
    contentPadding: PaddingValues,
) {
    val spacing = LocalSpacing.current
    val selected = rememberSaveableStringList()
    val options = starterChoreOptions.map { option ->
        StarterChore(
            name = stringResource(option.name),
            category = option.category,
            schedule = ChoreSchedule.EveryDays(option.everyDays),
        )
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(spacing.small),
    ) {
        SectionHeader(title = stringResource(R.string.chores_starter_title))
        Text(
            text = stringResource(R.string.chores_starter_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ListGroup {
            options.forEachIndexed { index, chore ->
                if (index > 0) HorizontalDivider(modifier = Modifier.padding(horizontal = spacing.medium))
                val checked = chore.name in selected
                val toggle = { if (checked) selected.remove(chore.name) else selected.add(chore.name) }
                ChoreListRow(
                    leading = { IconCircle(icon = chore.category.toIcon()) },
                    title = chore.name,
                    subtitle = choreScheduleLabel(chore.schedule),
                    trailing = { Checkbox(checked = checked, onCheckedChange = { toggle() }) },
                    onClick = { toggle() },
                )
            }
        }
        PrimaryButton(
            text = if (selected.isEmpty()) {
                stringResource(R.string.chores_starter_add_none)
            } else {
                pluralStringResource(R.plurals.chores_starter_add, selected.size, selected.size)
            },
            onClick = { onAdd(options.filter { it.name in selected }) },
            enabled = selected.isNotEmpty(),
            modifier = Modifier.padding(top = spacing.small),
        )
    }
}
