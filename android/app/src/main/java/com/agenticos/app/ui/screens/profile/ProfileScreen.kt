package com.agenticos.app.ui.screens.profile

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.agenticos.app.R
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle

@Composable
fun ProfileRoute(
    onBack: () -> Unit,
    onSignedOut: () -> Unit,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.effects.collect { effect ->
            when (effect) {
                ProfileUiEffect.NavigateBack -> onBack()
                ProfileUiEffect.NavigateToAuth -> onSignedOut()
            }
        }
    }

    ProfileScreen(state = state, onEvent = viewModel::onEvent)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    state: ProfileUiState,
    onEvent: (ProfileUiEvent) -> Unit,
) {
    val semantic = LocalAtelierColors.current
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var showKeyPlaintext by rememberSaveable { mutableStateOf(false) }

    if (state.confirmRemoveApiKeyDialog) {
        AlertDialog(
            onDismissRequest = { onEvent(ProfileUiEvent.ShowRemoveApiKeyConfirm(false)) },
            title = { Text("Remove NVIDIA NIM API Key") },
            text = {
                Text(
                    "Deleting your personal NVIDIA NIM API key erases the encrypted key from your isolated profile. " +
                        "Requests will fall back to the shared pool only if enabled by the server."
                )
            },
            confirmButton = {
                Button(
                    onClick = { onEvent(ProfileUiEvent.ConfirmRemoveApiKey) },
                    colors = ButtonDefaults.buttonColors(containerColor = semantic.errorCoral),
                ) {
                    Text("Remove Key")
                }
            },
            dismissButton = {
                TextButton(onClick = { onEvent(ProfileUiEvent.ShowRemoveApiKeyConfirm(false)) }) {
                    Text(stringResource(R.string.action_dismiss))
                }
            },
        )
    }

    if (state.showKeyHelpDialog) {
        AlertDialog(
            onDismissRequest = { onEvent(ProfileUiEvent.ShowKeyHelpDialog(false)) },
            title = { Text("How to Get Your NVIDIA NIM Key") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("1. Open build.nvidia.com/explore/discover and sign in (free Developer account).", style = MaterialTheme.typography.bodySmall)
                    Text("2. Select any NIM model (e.g. Llama or Nemotron) and click 'Get API Key'.", style = MaterialTheme.typography.bodySmall)
                    Text("3. Generate a key and copy the nvapi-... token.", style = MaterialTheme.typography.bodySmall)
                    Text("4. Paste it in your profile. It is HMAC-hashed and AES-GCM encrypted under your isolated user space.", style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://build.nvidia.com/explore/discover")))
                            }
                        },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Open build.nvidia.com/explore/discover")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onEvent(ProfileUiEvent.ShowKeyHelpDialog(false)) }) {
                    Text(stringResource(R.string.action_dismiss))
                }
            },
        )
    }

    if (state.confirmRegenerateDialog) {
        AlertDialog(
            onDismissRequest = { onEvent(ProfileUiEvent.ShowRegenerateConfirm(false)) },
            title = { Text(stringResource(R.string.action_regenerate_code)) },
            text = { Text("Generating a new recovery code invalidates your previous recovery code.") },
            confirmButton = {
                Button(onClick = { onEvent(ProfileUiEvent.ConfirmRegenerateRecoveryCode) }) {
                    Text(stringResource(R.string.action_regenerate_code))
                }
            },
            dismissButton = {
                TextButton(onClick = { onEvent(ProfileUiEvent.ShowRegenerateConfirm(false)) }) {
                    Text(stringResource(R.string.action_dismiss))
                }
            },
        )
    }

    if (state.confirmSignOutDialog) {
        AlertDialog(
            onDismissRequest = { onEvent(ProfileUiEvent.ShowSignOutConfirm(false)) },
            title = { Text(stringResource(R.string.action_sign_out)) },
            text = { Text("Clear encrypted session credentials and sign out from this device?") },
            confirmButton = {
                Button(
                    onClick = { onEvent(ProfileUiEvent.ConfirmSignOut) },
                    colors = ButtonDefaults.buttonColors(containerColor = semantic.errorCoral),
                ) {
                    Text(stringResource(R.string.action_sign_out))
                }
            },
            dismissButton = {
                TextButton(onClick = { onEvent(ProfileUiEvent.ShowSignOutConfirm(false)) }) {
                    Text(stringResource(R.string.action_dismiss))
                }
            },
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(stringResource(R.string.title_profile)) },
                navigationIcon = {
                    IconButton(
                        onClick = { onEvent(ProfileUiEvent.NavigateBack) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 580.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(semantic.quizSelectedSurface),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = state.user?.username?.firstOrNull()?.uppercase() ?: "A",
                                style = MaterialTheme.typography.titleLarge,
                                color = semantic.signal,
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = state.user?.username ?: "Loading…",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = state.user?.role?.replaceFirstChar { it.uppercase() } ?: "Member",
                                        style = MonoTelemetryStyle,
                                        color = semantic.telemetrySky,
                                    )
                                }
                            }
                            Text(
                                text = state.serverUrl,
                                style = MonoTelemetryStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (!state.statusMessage.isNullOrBlank()) {
                    Text(
                        text = state.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.signal,
                    )
                }
                if (!state.errorMessage.isNullOrBlank()) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = semantic.errorCoral,
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Outlined.Key, contentDescription = null, tint = semantic.signal, modifier = Modifier.size(20.dp))
                                Text(
                                    text = "NVIDIA NIM API Key",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }
                            TextButton(onClick = { onEvent(ProfileUiEvent.ShowKeyHelpDialog(true)) }) {
                                Text("How to get")
                            }
                        }

                        val keyStatusText = when {
                            state.user?.hasApiKey == true -> "Personal key: ${state.user.apiKeyMasked ?: "Saved"} (hash: ${state.user.keyHashPrefix ?: "—"})"
                            state.user?.serverFallbackAvailable == true -> "No personal key set · Using shared server fallback"
                            else -> "No personal key set · Required before running requests"
                        }
                        Text(
                            text = keyStatusText,
                            style = MonoTelemetryStyle,
                            color = if (state.user?.hasApiKey == true) semantic.signal else MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        OutlinedTextField(
                            value = state.apiKeyDraft,
                            onValueChange = { onEvent(ProfileUiEvent.ApiKeyDraftChanged(it)) },
                            label = { Text("Enter nvapi-... API key") },
                            placeholder = { Text("nvapi-xxxxxxxxxxxxxxxx") },
                            singleLine = true,
                            textStyle = MonoTelemetryStyle,
                            visualTransformation = if (showKeyPlaintext) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showKeyPlaintext = !showKeyPlaintext }) {
                                    Icon(
                                        imageVector = if (showKeyPlaintext) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = null,
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = { onEvent(ProfileUiEvent.SaveApiKey) },
                                enabled = !state.isSavingApiKey && state.apiKeyDraft.trim().length >= 12,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                            ) {
                                if (state.isSavingApiKey) {
                                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                } else {
                                    Text("Verify & Save Key")
                                }
                            }
                            if (state.user?.hasApiKey == true) {
                                OutlinedButton(
                                    onClick = { onEvent(ProfileUiEvent.ShowRemoveApiKeyConfirm(true)) },
                                    border = BorderStroke(1.dp, semantic.errorCoral),
                                    shape = CircleShape,
                                    modifier = Modifier.height(48.dp),
                                ) {
                                    Text("Remove", color = semantic.errorCoral)
                                }
                            }
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.section_credentials),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        OutlinedTextField(
                            value = state.currentPassword,
                            onValueChange = { onEvent(ProfileUiEvent.CurrentPasswordChanged(it)) },
                            label = { Text(stringResource(R.string.label_current_password)) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.newUsername,
                            onValueChange = { onEvent(ProfileUiEvent.NewUsernameChanged(it)) },
                            label = { Text(stringResource(R.string.label_new_username)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = state.newPassword,
                            onValueChange = { onEvent(ProfileUiEvent.NewPasswordChanged(it)) },
                            label = { Text(stringResource(R.string.label_new_password)) },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(
                            onClick = { onEvent(ProfileUiEvent.SaveCredentials) },
                            enabled = !state.isSavingCredentials,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            if (state.isSavingCredentials) {
                                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                            } else {
                                Text(stringResource(R.string.action_save_credentials))
                            }
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.section_recovery),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(semantic.codeWell)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = state.recoveryCodePreview ?: "AOS-••••-••••-••••",
                                style = MonoTelemetryStyle,
                                color = if (state.recoveryCodePreview != null) {
                                    semantic.signal
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            if (state.recoveryCodePreview != null) {
                                IconButton(
                                    onClick = { clipboard.setText(AnnotatedString(state.recoveryCodePreview)) },
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Icon(Icons.Outlined.ContentCopy, contentDescription = stringResource(R.string.action_copy))
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = { onEvent(ProfileUiEvent.ShowRegenerateConfirm(true)) },
                            enabled = !state.isRegeneratingCode,
                            shape = CircleShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text(stringResource(R.string.action_regenerate_code))
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = { onEvent(ProfileUiEvent.ShowSignOutConfirm(true)) },
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(stringResource(R.string.action_switch_account))
                    }
                    OutlinedButton(
                        onClick = { onEvent(ProfileUiEvent.ShowSignOutConfirm(true)) },
                        border = BorderStroke(1.dp, semantic.errorCoral),
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.action_sign_out),
                            color = semantic.errorCoral,
                        )
                    }
                }
            }
        }
    }
}
