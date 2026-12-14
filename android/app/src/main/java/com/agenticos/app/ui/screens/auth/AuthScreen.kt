package com.agenticos.app.ui.screens.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.agenticos.app.R
import com.agenticos.app.domain.model.ThemeMode
import com.agenticos.app.ui.components.KernelMarkIcon
import com.agenticos.app.ui.components.tapOnlyFocus
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle

@Composable
fun AuthRoute(
    onAuthenticated: () -> Unit,
    viewModel: AuthViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                AuthUiEffect.NavigateToWorkspace -> onAuthenticated()
            }
        }
    }

    AuthScreen(state = state, onEvent = viewModel::onEvent)
}

@Composable
fun AuthScreen(
    state: AuthUiState,
    onEvent: (AuthUiEvent) -> Unit,
) {
    val semantic = LocalAtelierColors.current
    val clipboard = LocalClipboardManager.current
    var serverUrlVisible by remember { mutableStateOf(false) }

    if (!state.generatedRecoveryCode.isNullOrBlank()) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.section_recovery)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Save this one-time recovery code. It will not be shown again.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Surface(
                        color = semantic.codeWell,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = state.generatedRecoveryCode,
                                style = MonoTelemetryStyle,
                                color = semantic.signal,
                            )
                            TextButton(
                                onClick = { clipboard.setText(AnnotatedString(state.generatedRecoveryCode)) },
                            ) {
                                Text(stringResource(R.string.action_copy))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { onEvent(AuthUiEvent.ContinueAfterRecoveryNotice) }) {
                    Text("Continue")
                }
            },
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        if (state.isBootstrapping) {
            CircularProgressIndicator(color = semantic.signal)
            return@Box
        }

        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    KernelMarkIcon(size = 28.dp)
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = stringResource(R.string.app_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(
                    onClick = { onEvent(AuthUiEvent.CycleThemeMode) },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = if (state.themeMode == ThemeMode.LIGHT) {
                            Icons.Outlined.DarkMode
                        } else {
                            Icons.Outlined.LightMode
                        },
                        contentDescription = stringResource(R.string.label_theme_mode),
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    val tabs = buildList {
                        if (state.serverInitialized) add(AuthTab.SIGN_IN to stringResource(R.string.tab_sign_in))
                        if (!state.serverInitialized || state.allowRegistration) {
                            add(AuthTab.SIGN_UP to stringResource(R.string.tab_sign_up))
                        }
                    }

                    if (tabs.size > 1) {
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            tabs.forEachIndexed { idx, (tab, label) ->
                                SegmentedButton(
                                    selected = state.activeTab == tab,
                                    onClick = { onEvent(AuthUiEvent.SelectTab(tab)) },
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = tabs.size),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Text(label, maxLines = 1)
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onEvent(AuthUiEvent.ToggleServerSection) }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Dns,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Server status",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ConnectionBadge(state.connectionState)
                            Icon(
                                imageVector = if (state.serverExpanded) {
                                    Icons.Outlined.KeyboardArrowUp
                                } else {
                                    Icons.Outlined.KeyboardArrowDown
                                },
                                contentDescription = stringResource(R.string.show_server_settings),
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    AnimatedVisibility(visible = state.serverExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = state.serverUrl,
                                onValueChange = { onEvent(AuthUiEvent.ServerUrlChanged(it)) },
                                label = { Text(stringResource(R.string.label_server_url)) },
                                textStyle = MonoTelemetryStyle,
                                singleLine = true,
                                visualTransformation = if (serverUrlVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { serverUrlVisible = !serverUrlVisible }) {
                                            Icon(
                                                imageVector = if (serverUrlVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                                contentDescription = if (serverUrlVisible) "Hide server URL" else "Show server URL",
                                            )
                                        }
                                        TextButton(
                                            onClick = { onEvent(AuthUiEvent.CheckServerConnection) },
                                            enabled = state.connectionState != ConnectionProbeState.CHECKING,
                                        ) {
                                            Text(stringResource(R.string.action_check))
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (state.connectionDetail.isNotBlank()) {
                                Text(
                                    text = state.connectionDetail,
                                    style = MonoTelemetryStyle,
                                    color = if (state.connectionState == ConnectionProbeState.CONNECTED) {
                                        semantic.signal
                                    } else {
                                        semantic.errorCoral
                                    },
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = state.username,
                        onValueChange = { onEvent(AuthUiEvent.UsernameChanged(it)) },
                        label = { Text(stringResource(R.string.label_username)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .tapOnlyFocus()
                            .semantics { contentType = ContentType.Username },
                    )

                    if (state.activeTab == AuthTab.RESET) {
                        OutlinedTextField(
                            value = state.recoveryCode,
                            onValueChange = { onEvent(AuthUiEvent.RecoveryCodeChanged(it)) },
                            label = { Text(stringResource(R.string.label_recovery_code)) },
                            textStyle = MonoTelemetryStyle,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    OutlinedTextField(
                        value = state.password,
                        onValueChange = { onEvent(AuthUiEvent.PasswordChanged(it)) },
                        label = {
                            Text(
                                stringResource(
                                    if (state.activeTab == AuthTab.RESET) R.string.label_new_password else R.string.label_password
                                )
                            )
                        },
                        singleLine = true,
                        visualTransformation = if (state.passwordVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { onEvent(AuthUiEvent.Submit) }),
                        trailingIcon = {
                            IconButton(
                                onClick = { onEvent(AuthUiEvent.TogglePasswordVisibility) },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = if (state.passwordVisible) {
                                        Icons.Outlined.VisibilityOff
                                    } else {
                                        Icons.Outlined.Visibility
                                    },
                                    contentDescription = null,
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentType = if (state.activeTab == AuthTab.SIGN_UP || state.activeTab == AuthTab.RESET) {
                                    ContentType.NewPassword
                                } else {
                                    ContentType.Password
                                }
                            },
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onEvent(AuthUiEvent.ToggleRememberCredentials) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(
                            checked = state.rememberCredentials,
                            onCheckedChange = { onEvent(AuthUiEvent.ToggleRememberCredentials) },
                        )
                        Text(
                            text = stringResource(R.string.label_remember_credentials),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (!state.errorMessage.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ErrorOutline,
                                    contentDescription = null,
                                    tint = semantic.errorCoral,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = state.errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }

                    Button(
                        onClick = { onEvent(AuthUiEvent.Submit) },
                        enabled = !state.isSubmitting,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                    ) {
                        if (state.isSubmitting) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            val buttonLabel = when (state.activeTab) {
                                AuthTab.SIGN_IN -> stringResource(R.string.tab_sign_in)
                                AuthTab.SIGN_UP -> stringResource(R.string.action_create_account)
                                AuthTab.RESET -> stringResource(R.string.action_reset_password)
                            }
                            Text(buttonLabel, style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    if (state.serverInitialized) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            TextButton(onClick = { onEvent(AuthUiEvent.ToggleResetOption) }) {
                                Text(
                                    text = stringResource(
                                        if (state.activeTab == AuthTab.RESET) R.string.action_back_to_sign_in
                                        else R.string.action_forgot_recovery
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.auth_local_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ConnectionBadge(connectionState: ConnectionProbeState) {
    val semantic = LocalAtelierColors.current
    when (connectionState) {
        ConnectionProbeState.CHECKING -> Text(
            text = stringResource(R.string.status_checking),
            style = MonoTelemetryStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ConnectionProbeState.CONNECTED -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.CheckCircle,
                contentDescription = null,
                tint = semantic.signal,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = stringResource(R.string.status_connected),
                style = MonoTelemetryStyle,
                color = semantic.signal,
            )
        }
        ConnectionProbeState.UNAVAILABLE -> Text(
            text = stringResource(R.string.status_offline),
            style = MonoTelemetryStyle,
            color = semantic.errorCoral,
        )
        ConnectionProbeState.IDLE -> Unit
    }
}
