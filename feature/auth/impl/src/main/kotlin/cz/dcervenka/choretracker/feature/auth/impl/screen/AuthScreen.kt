package cz.dcervenka.choretracker.feature.auth.impl.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import cz.dcervenka.choretracker.core.design.ChoreTrackerTheme
import cz.dcervenka.choretracker.core.design.LocalSpacing
import cz.dcervenka.choretracker.core.design.R
import cz.dcervenka.choretracker.core.design.components.ChoreScaffold
import cz.dcervenka.choretracker.core.design.components.PrimaryButton
import cz.dcervenka.choretracker.core.design.toStringRes
import cz.dcervenka.choretracker.feature.auth.impl.contract.AuthMode
import cz.dcervenka.choretracker.feature.auth.impl.contract.AuthUiIntent
import cz.dcervenka.choretracker.feature.auth.impl.contract.AuthUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AuthScreen(
    uiState: AuthUiState,
    onIntent: (AuthUiIntent) -> Unit,
) {
    val spacing = LocalSpacing.current
    var isPasswordVisible by remember { mutableStateOf(false) }

    ChoreScaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(spacing.large)
                .imePadding()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(spacing.medium),
        ) {
            Text(
                text = stringResource(R.string.auth_title),
                style = MaterialTheme.typography.displaySmall,
            )
            Text(
                text = stringResource(R.string.auth_subtitle),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (uiState.requiresConfiguration) {
                Card {
                    Text(
                        text = stringResource(R.string.auth_firebase_not_configured),
                        modifier = Modifier.padding(spacing.medium),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                AuthMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = uiState.authMode == mode,
                        onClick = { onIntent(AuthUiIntent.AuthModeChanged(mode)) },
                        enabled = !uiState.isWorking,
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = AuthMode.entries.size),
                        label = {
                            Text(
                                text = if (mode == AuthMode.SIGN_IN) {
                                    stringResource(R.string.auth_sign_in)
                                } else {
                                    stringResource(R.string.auth_create_account)
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
            if (uiState.isWorking) {
                Column(verticalArrangement = Arrangement.spacedBy(spacing.small)) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    uiState.workingMessage?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            uiState.error?.let { error ->
                Text(
                    text = stringResource(error.toStringRes()),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (uiState.authMode == AuthMode.SIGN_UP) {
                OutlinedTextField(
                    value = uiState.displayName,
                    onValueChange = { onIntent(AuthUiIntent.DisplayNameChanged(it)) },
                    label = { Text(text = stringResource(R.string.auth_display_name)) },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        autoCorrectEnabled = true,
                    ),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OutlinedTextField(
                value = uiState.email,
                onValueChange = { onIntent(AuthUiIntent.EmailChanged(it)) },
                label = { Text(text = stringResource(R.string.auth_email)) },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Email,
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                ),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = uiState.password,
                onValueChange = { onIntent(AuthUiIntent.PasswordChanged(it)) },
                label = { Text(text = stringResource(R.string.auth_password)) },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                ),
                visualTransformation = if (isPasswordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                        Icon(
                            imageVector = if (isPasswordVisible) {
                                Icons.Outlined.VisibilityOff
                            } else {
                                Icons.Outlined.Visibility
                            },
                            contentDescription = stringResource(
                                if (isPasswordVisible) {
                                    R.string.auth_password_hide
                                } else {
                                    R.string.auth_password_show
                                },
                            ),
                        )
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (uiState.authMode == AuthMode.SIGN_IN) {
                val resetEmailLanguage = stringResource(R.string.auth_password_reset_language)
                TextButton(
                    onClick = { onIntent(AuthUiIntent.ForgotPasswordClicked(resetEmailLanguage)) },
                    modifier = Modifier.align(Alignment.End),
                    enabled = !uiState.isWorking,
                ) {
                    Text(text = stringResource(R.string.auth_forgot_password))
                }
                uiState.passwordResetSentTo?.let { email ->
                    Text(
                        text = stringResource(R.string.auth_password_reset_sent, email),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            PrimaryButton(
                text = if (uiState.authMode == AuthMode.SIGN_IN) {
                    stringResource(R.string.auth_sign_in)
                } else {
                    stringResource(R.string.auth_create_account)
                },
                onClick = {
                    onIntent(
                        if (uiState.authMode == AuthMode.SIGN_IN) {
                            AuthUiIntent.SignInClicked
                        } else {
                            AuthUiIntent.SignUpClicked
                        },
                    )
                },
                enabled = !uiState.isWorking,
                loading = uiState.isWorking && !uiState.isSendingPasswordReset,
            )
            TextButton(
                onClick = { onIntent(AuthUiIntent.ContinuePreviewClicked) },
                modifier = Modifier.fillMaxWidth(),
                enabled = !uiState.isWorking,
            ) {
                Text(text = stringResource(R.string.auth_continue_preview))
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun AuthScreenPreview() {
    ChoreTrackerTheme {
        AuthScreen(
            uiState = AuthUiState(
                authMode = AuthMode.SIGN_UP,
                displayName = "Dana",
                email = "dana@example.com",
                password = "password",
                requiresConfiguration = true,
            ),
            onIntent = {},
        )
    }
}
