package cz.dcervenka.choretracker.feature.onboarding.impl.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cz.dcervenka.choretracker.core.design.ChoreTrackerTheme
import cz.dcervenka.choretracker.core.design.LocalSpacing
import cz.dcervenka.choretracker.core.design.R
import cz.dcervenka.choretracker.core.design.components.BalanceCard
import cz.dcervenka.choretracker.core.design.components.ChoreGroupLabel
import cz.dcervenka.choretracker.core.design.components.ChoreListRow
import cz.dcervenka.choretracker.core.design.components.ChoreScaffold
import cz.dcervenka.choretracker.core.design.components.ChoreTurnLine
import cz.dcervenka.choretracker.core.design.components.DoneButton
import cz.dcervenka.choretracker.core.design.components.FreshnessBar
import cz.dcervenka.choretracker.core.design.components.IconCircle
import cz.dcervenka.choretracker.core.design.components.ListGroup
import cz.dcervenka.choretracker.core.design.components.PersonalChoreLabel
import cz.dcervenka.choretracker.core.design.components.PrimaryButton
import cz.dcervenka.choretracker.core.design.components.choreScheduleLabel
import cz.dcervenka.choretracker.core.design.toIcon
import cz.dcervenka.choretracker.core.model.chore.ChoreCategory
import cz.dcervenka.choretracker.core.model.chore.ChoreSchedule
import cz.dcervenka.choretracker.core.model.household.HouseholdMember
import cz.dcervenka.choretracker.core.model.household.HouseholdRole
import cz.dcervenka.choretracker.core.model.stats.BalanceSummary
import cz.dcervenka.choretracker.core.model.stats.ChoreTurn
import kotlinx.coroutines.launch
import kotlinx.datetime.DayOfWeek

private const val PAGE_COUNT = 4

@Composable
fun IntroScreen(onFinish: () -> Unit, finishLabel: String = stringResource(R.string.intro_get_started)) {
    val spacing = LocalSpacing.current
    val pagerState = rememberPagerState(pageCount = { PAGE_COUNT })
    val scope = rememberCoroutineScope()

    BackHandler(enabled = pagerState.currentPage > 0) {
        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
    }

    ChoreScaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(vertical = spacing.medium),
            verticalArrangement = Arrangement.spacedBy(spacing.medium),
        ) {
            TextButton(
                onClick = onFinish,
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(horizontal = spacing.medium),
            ) {
                Text(stringResource(R.string.intro_skip))
            }
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) { page ->
                when (page) {
                    0 -> IntroPage(
                        title = stringResource(R.string.intro_log_title),
                        body = stringResource(R.string.intro_log_body),
                    ) { LogIllustration() }
                    1 -> IntroPage(
                        title = stringResource(R.string.intro_organize_title),
                        body = stringResource(R.string.intro_organize_body),
                    ) { OrganizeIllustration() }
                    2 -> IntroPage(
                        title = stringResource(R.string.intro_balance_title),
                        body = stringResource(R.string.intro_balance_body),
                    ) { BalanceIllustration() }
                    else -> IntroPage(
                        title = stringResource(R.string.intro_share_title),
                        body = stringResource(R.string.intro_share_body),
                    ) { ShareIllustration() }
                }
            }
            Row(
                modifier = Modifier.align(Alignment.CenterHorizontally),
                horizontalArrangement = Arrangement.spacedBy(spacing.small),
            ) {
                repeat(PAGE_COUNT) { page ->
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(
                                color = if (page == pagerState.currentPage) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                },
                                shape = CircleShape,
                            ),
                    )
                }
            }
            val isLastPage = pagerState.currentPage == PAGE_COUNT - 1
            PrimaryButton(
                text = if (isLastPage) finishLabel else stringResource(R.string.intro_next),
                onClick = {
                    if (isLastPage) {
                        onFinish()
                    } else {
                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                    }
                },
                modifier = Modifier.padding(horizontal = spacing.large),
            )
        }
    }
}

@Composable
private fun IntroPage(title: String, body: String, illustration: @Composable () -> Unit) {
    val spacing = LocalSpacing.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = spacing.large),
        verticalArrangement = Arrangement.spacedBy(spacing.medium),
    ) {
        // Sample data, so a screen reader goes straight to the text.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 240.dp)
                .clip(MaterialTheme.shapes.large)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(spacing.medium)
                .clearAndSetSemantics {},
            contentAlignment = Alignment.Center,
        ) {
            illustration()
        }
        Text(
            text = title,
            style = MaterialTheme.typography.displaySmall,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LogIllustration() {
    ListGroup {
        SampleChoreRow(
            category = ChoreCategory.COOKING,
            name = stringResource(R.string.chore_suggestion_dishes),
            everyDays = 2,
            daysSinceLast = 3,
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = LocalSpacing.current.medium))
        SampleChoreRow(
            category = ChoreCategory.CLEANING,
            name = stringResource(R.string.chore_suggestion_vacuuming),
            everyDays = 7,
            daysSinceLast = 4,
        )
    }
}

// The check works here too: tapping it shows what logging does to the row.
@Composable
private fun SampleChoreRow(category: ChoreCategory, name: String, everyDays: Int, daysSinceLast: Int) {
    var done by rememberSaveable { mutableStateOf(false) }
    val days = if (done) 0 else daysSinceLast
    val overdue = days >= everyDays
    ChoreListRow(
        leading = { IconCircle(icon = category.toIcon()) },
        title = name,
        subtitle = listOf(
            choreScheduleLabel(ChoreSchedule.EveryDays(everyDays)),
            pluralStringResource(R.plurals.dashboard_days_since_last, days, days),
        ).joinToString(" · "),
        subtitleColor = if (overdue) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
        trailing = {
            DoneButton(
                filled = overdue,
                onClick = { done = !done },
                contentDescription = stringResource(R.string.common_mark_done, name),
            )
        },
        belowSubtitle = {
            FreshnessBar(
                fraction = days.toFloat() / everyDays,
                color = if (overdue) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
            )
        },
    )
}

@Composable
private fun OrganizeIllustration() {
    val divider = @Composable {
        HorizontalDivider(modifier = Modifier.padding(horizontal = LocalSpacing.current.medium))
    }
    ListGroup {
        ChoreListRow(
            leading = { IconCircle(icon = ChoreCategory.CLEANING.toIcon()) },
            title = stringResource(R.string.chore_suggestion_trash),
            subtitle = choreScheduleLabel(ChoreSchedule.Weekdays(setOf(DayOfWeek.MONDAY, DayOfWeek.THURSDAY))),
        )
        divider()
        ChoreListRow(
            leading = { IconCircle(icon = ChoreCategory.CLEANING.toIcon()) },
            title = stringResource(R.string.chore_suggestion_bathroom),
            subtitle = choreScheduleLabel(ChoreSchedule.EveryDays(7)),
            belowSubtitle = { ChoreGroupLabel(groupName = stringResource(R.string.intro_sample_group)) },
        )
        divider()
        ChoreListRow(
            leading = { IconCircle(icon = ChoreCategory.SHOPPING.toIcon()) },
            title = stringResource(R.string.chore_suggestion_pharmacy),
            subtitle = choreScheduleLabel(ChoreSchedule.MonthDay(1)),
            belowSubtitle = { PersonalChoreLabel() },
        )
    }
}

@Composable
private fun BalanceIllustration() {
    val members = listOf(
        sampleMember("1", stringResource(R.string.intro_sample_member_one)),
        sampleMember("2", stringResource(R.string.intro_sample_member_two)),
    )
    BalanceCard(
        balance = BalanceSummary(
            leaderMemberId = "1",
            laggingMemberId = "2",
            gap = 5,
            countsByMemberId = mapOf("1" to 14, "2" to 9),
        ),
        members = members,
    )
}

private fun sampleMember(id: String, name: String) = HouseholdMember(
    id = id,
    householdId = "",
    userId = null,
    displayName = name,
    role = HouseholdRole.MEMBER,
)

@Composable
private fun ShareIllustration() {
    val otherName = stringResource(R.string.intro_sample_member_two)
    val divider = @Composable {
        HorizontalDivider(modifier = Modifier.padding(horizontal = LocalSpacing.current.medium))
    }
    ListGroup {
        ChoreListRow(
            leading = { IconCircle(icon = ChoreCategory.CLEANING.toIcon()) },
            title = stringResource(R.string.chore_suggestion_laundry),
            belowSubtitle = { ChoreTurnLine(turn = ChoreTurn(memberId = "1", memberName = "", isCurrentUser = true)) },
        )
        divider()
        ChoreListRow(
            leading = { IconCircle(icon = ChoreCategory.OUTDOOR.toIcon()) },
            title = stringResource(R.string.chore_suggestion_take_out_bins),
            belowSubtitle = {
                ChoreTurnLine(turn = ChoreTurn(memberId = "2", memberName = otherName, isCurrentUser = false))
            },
        )
        divider()
        ChoreListRow(
            leading = { IconCircle(icon = ChoreCategory.SHOPPING.toIcon()) },
            title = stringResource(R.string.chore_suggestion_groceries),
            subtitle = listOf(
                stringResource(R.string.dashboard_asked_of_you),
                stringResource(R.string.dashboard_request_from, otherName),
            ).joinToString(" · "),
        )
    }
}

@Preview(showBackground = true, heightDp = 800)
@Composable
private fun IntroScreenPreview() {
    ChoreTrackerTheme {
        IntroScreen(onFinish = {})
    }
}
