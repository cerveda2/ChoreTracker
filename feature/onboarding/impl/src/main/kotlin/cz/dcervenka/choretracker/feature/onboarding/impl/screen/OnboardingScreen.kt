package cz.dcervenka.choretracker.feature.onboarding.impl.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.GroupAdd
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.sp
import cz.dcervenka.choretracker.core.design.ChoreFonts
import cz.dcervenka.choretracker.core.design.ChoreTrackerTheme
import cz.dcervenka.choretracker.core.design.LocalSpacing
import cz.dcervenka.choretracker.core.design.R
import cz.dcervenka.choretracker.core.design.components.ChoreListRow
import cz.dcervenka.choretracker.core.design.components.ChoreScaffold
import cz.dcervenka.choretracker.core.design.components.IconCircle
import cz.dcervenka.choretracker.core.design.components.ListGroup
import cz.dcervenka.choretracker.core.design.components.PrimaryButton
import cz.dcervenka.choretracker.core.design.toStringRes
import cz.dcervenka.choretracker.feature.onboarding.impl.contract.OnboardingUiIntent
import cz.dcervenka.choretracker.feature.onboarding.impl.contract.OnboardingUiState

private enum class HouseholdChoice { START, JOIN }

@Composable
fun OnboardingScreen(
    uiState: OnboardingUiState,
    onIntent: (OnboardingUiIntent) -> Unit,
    onScanQr: () -> Unit,
) {
    val spacing = LocalSpacing.current
    var choice by rememberSaveable {
        mutableStateOf(if (uiState.inviteCode.isNotBlank()) HouseholdChoice.JOIN else null)
    }
    val toggle: (HouseholdChoice) -> Unit = { picked -> choice = picked.takeUnless { it == choice } }

    ChoreScaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(spacing.large),
            verticalArrangement = Arrangement.spacedBy(spacing.medium),
        ) {
            Text(
                text = stringResource(R.string.auth_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.onboarding_title),
                style = MaterialTheme.typography.displaySmall,
            )
            Text(
                text = stringResource(R.string.onboarding_explainer),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (uiState.isRestoringRemoteHousehold || uiState.restoreError != null) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (uiState.restoreError != null) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(spacing.medium),
                        verticalArrangement = Arrangement.spacedBy(spacing.xSmall),
                    ) {
                        Text(
                            text = stringResource(
                                if (uiState.restoreError != null) {
                                    R.string.onboarding_restore_failed_title
                                } else {
                                    R.string.onboarding_restoring_title
                                },
                            ),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = if (uiState.restoreError != null) {
                                stringResource(R.string.onboarding_restore_failed_message)
                            } else {
                                stringResource(R.string.onboarding_restoring_message)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            uiState.error?.let { error ->
                Text(stringResource(error.toStringRes()), color = MaterialTheme.colorScheme.error)
            }
            HouseholdChoiceCard(
                icon = Icons.Outlined.Home,
                title = stringResource(R.string.onboarding_start_title),
                subtitle = stringResource(R.string.onboarding_start_subtitle),
                expanded = choice == HouseholdChoice.START,
                onClick = { toggle(HouseholdChoice.START) },
            ) {
                CreateHouseholdForm(uiState = uiState, onIntent = onIntent)
            }
            HouseholdChoiceCard(
                icon = Icons.Outlined.GroupAdd,
                title = stringResource(R.string.onboarding_join_title),
                subtitle = stringResource(R.string.onboarding_join_subtitle),
                expanded = choice == HouseholdChoice.JOIN,
                onClick = { toggle(HouseholdChoice.JOIN) },
            ) {
                JoinHouseholdForm(uiState = uiState, onIntent = onIntent, onScanQr = onScanQr)
            }
        }
    }
}

@Composable
private fun HouseholdChoiceCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    expanded: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val spacing = LocalSpacing.current
    ListGroup {
        ChoreListRow(
            leading = {
                if (expanded) {
                    IconCircle(
                        icon = icon,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                } else {
                    IconCircle(icon = icon)
                }
            },
            title = title,
            subtitle = subtitle,
            trailing = {
                Icon(
                    imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            onClick = onClick,
        )
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = spacing.medium, end = spacing.medium, bottom = spacing.medium),
                verticalArrangement = Arrangement.spacedBy(spacing.medium),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun CreateHouseholdForm(
    uiState: OnboardingUiState,
    onIntent: (OnboardingUiIntent) -> Unit,
) {
    OutlinedTextField(
        value = uiState.householdName,
        onValueChange = { onIntent(OnboardingUiIntent.HouseholdNameChanged(it)) },
        label = { Text(stringResource(R.string.onboarding_household_name)) },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Words,
            autoCorrectEnabled = true,
        ),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    if (uiState.canEditDisplayName) {
        OutlinedTextField(
            value = uiState.displayName,
            onValueChange = { onIntent(OnboardingUiIntent.DisplayNameChanged(it)) },
            label = { Text(stringResource(R.string.onboarding_your_name)) },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                autoCorrectEnabled = true,
            ),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    PrimaryButton(
        text = stringResource(R.string.onboarding_create_household),
        onClick = { onIntent(OnboardingUiIntent.CreateHousehold) },
        enabled = !uiState.isWorking && uiState.householdName.isNotBlank(),
    )
    Text(
        text = stringResource(R.string.onboarding_footnote),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun JoinHouseholdForm(
    uiState: OnboardingUiState,
    onIntent: (OnboardingUiIntent) -> Unit,
    onScanQr: () -> Unit,
) {
    OutlinedTextField(
        value = uiState.inviteCode,
        onValueChange = { onIntent(OnboardingUiIntent.InviteCodeChanged(it.uppercase())) },
        label = { Text(stringResource(R.string.onboarding_invite_code)) },
        textStyle = MaterialTheme.typography.titleMedium.copy(
            fontFamily = ChoreFonts.bricolageGrotesque(),
            fontWeight = FontWeight.SemiBold,
            fontSize = 18.sp,
        ),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
        ),
        trailingIcon = {
            IconButton(onClick = onScanQr) {
                Icon(
                    imageVector = Icons.Outlined.QrCodeScanner,
                    contentDescription = stringResource(R.string.onboarding_scan),
                )
            }
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    PrimaryButton(
        text = stringResource(R.string.onboarding_join_household),
        onClick = { onIntent(OnboardingUiIntent.JoinHousehold) },
        enabled = !uiState.isWorking && uiState.inviteCode.isNotBlank(),
    )
}

@Preview(showBackground = true, heightDp = 900)
@Composable
private fun OnboardingScreenPreview() {
    ChoreTrackerTheme {
        OnboardingScreen(
            uiState = OnboardingUiState(
                householdName = "Sunny Flat",
                displayName = "Dana",
                inviteCode = "HOME42",
            ),
            onIntent = {},
            onScanQr = {},
        )
    }
}
