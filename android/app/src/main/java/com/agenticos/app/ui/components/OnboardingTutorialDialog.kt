package com.agenticos.app.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Quiz
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.agenticos.app.domain.model.UserProfile
import com.agenticos.app.ui.theme.LocalAtelierColors
import com.agenticos.app.ui.theme.MonoTelemetryStyle

private data class TutorialPage(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val highlights: List<String>,
)

private val TutorialPages = listOf(
    TutorialPage(
        title = "Isolated Private Workspace",
        subtitle = "Step 1 of 7 · Your space stays strictly yours",
        icon = Icons.Outlined.Security,
        highlights = listOf(
            "Every user account has strictly isolated chats, uploads, memories, workspace files, and API keys.",
            "No files or secrets can ever cross into another user's workspace.",
            "Uploaded photos and generated deliverables automatically expire after 48 hours for hygiene.",
        ),
    ),
    TutorialPage(
        title = "Smart Model Router",
        subtitle = "Step 2 of 7 · Top center model selector pill",
        icon = Icons.Outlined.AutoAwesome,
        highlights = listOf(
            "Tap the model pill at the top center to pick Auto Fastest or any exact Chat/Vision/Agent NIM model.",
            "Manual selections never silently switch mid-request; if a model goes down, you choose whether to switch.",
            "Live latency telemetry (ms) and circuit status help you pick the fastest healthy endpoint.",
        ),
    ),
    TutorialPage(
        title = "Chat vs Agent & Camera Inputs",
        subtitle = "Step 3 of 7 · Composer dock controls",
        icon = Icons.Outlined.Build,
        highlights = listOf(
            "Chat mode is the fast default for conversation, coding help, tables, and visual Q&A.",
            "Agent mode unlocks web search, Python sandbox execution, Git, and PDF/XLSX/DOCX files with Tier-3 approvals.",
            "Camera & Gallery buttons automatically gray out when the selected model is text-only.",
        ),
    ),
    TutorialPage(
        title = "On-Device Personalities",
        subtitle = "Step 4 of 7 · Local prompt layers chip & Settings",
        icon = Icons.Outlined.Psychology,
        highlights = listOf(
            "Tap the Personality chip above messages to switch presets (Friendly, Concise, Teacher, Technical, etc.) anytime.",
            "Create custom personalities and adjust tone, length, and formatting directly on your phone.",
            "Your custom prompt layers stay local on this device and never override core safety rules.",
        ),
    ),
    TutorialPage(
        title = "Quizzes, Slides, Tables & Math",
        subtitle = "Step 5 of 7 · Rich interactive rendering",
        icon = Icons.Outlined.Quiz,
        highlights = listOf(
            "Multi-question MCQs consolidate cleanly into one interactive Quiz card with a single Submit button.",
            "Step-by-step explanations render as native interactive Slides with Play, Pause, and Fullscreen.",
            "Wide Markdown tables open Fullscreen with horizontal scrolling and one-tap CSV copy, plus KaTeX Math & HTML/SVG previews.",
        ),
    ),
    TutorialPage(
        title = "Memory, Files & Diagnostics Door",
        subtitle = "Step 6 of 7 · Top-right & Settings tools",
        icon = Icons.Outlined.Folder,
        highlights = listOf(
            "Brain icon opens Persistent Memory (FTS5) so key facts stay accurate across conversations.",
            "Folder icon opens Files & Deliverables showing generated artifacts and their 48h expiry countdown.",
            "Settings includes 'Export Chat History & App Config' to save redacted diagnostics to Downloads/AgenticOS/.",
        ),
    ),
    TutorialPage(
        title = "Add Your NVIDIA NIM API Key",
        subtitle = "Step 7 of 7 · Dedicated quota & hashed server storage",
        icon = Icons.Outlined.Key,
        highlights = listOf(
            "1. Tap 'Open build.nvidia.com/explore/discover' below and sign in with a free NVIDIA Developer account.",
            "2. Open any model card (e.g. Llama or Nemotron) -> tap 'Get API Key' -> 'Generate Key'.",
            "3. Copy the nvapi-... token and paste it below.",
            "4. Your key is HMAC-SHA256 hashed and AES-GCM encrypted under your isolated user profile.",
        ),
    ),
)

@Composable
fun OnboardingTutorialDialog(
    visible: Boolean,
    initialStep: Int = 0,
    user: UserProfile?,
    isSavingKey: Boolean,
    apiKeyError: String?,
    onSaveApiKey: (String) -> Unit,
    onFinishTutorial: () -> Unit,
) {
    if (!visible) return

    val semantic = LocalAtelierColors.current
    val context = LocalContext.current
    var stepIndex by rememberSaveable(visible, initialStep) {
        mutableIntStateOf(initialStep.coerceIn(0, TutorialPages.lastIndex))
    }
    var apiKeyDraft by rememberSaveable(visible) { mutableStateOf("") }
    var showKeyPlaintext by rememberSaveable(visible) { mutableStateOf(false) }

    val page = TutorialPages[stepIndex]
    val isLastStep = stepIndex == TutorialPages.lastIndex
    val progress = (stepIndex + 1).toFloat() / TutorialPages.size.toFloat()

    Dialog(
        onDismissRequest = onFinishTutorial,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .widthIn(max = 520.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LinearProgressIndicator(
                    progress = { progress },
                    color = semantic.signal,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape),
                )

                AnimatedContent(targetState = stepIndex, label = "tutorial_page") { idx ->
                    val current = TutorialPages[idx]
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(semantic.quizSelectedSurface),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = current.icon,
                                    contentDescription = null,
                                    tint = semantic.signal,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Column {
                                Text(
                                    text = current.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = current.subtitle,
                                    style = MonoTelemetryStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        current.highlights.forEach { bullet ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text(
                                    text = bullet,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                )
                            }
                        }

                        if (idx == TutorialPages.lastIndex) {
                            Spacer(modifier = Modifier.height(2.dp))
                            if (user?.hasApiKey == true) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(semantic.quizSelectedSurface)
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = semantic.signal, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = "Personal key active: ${user.apiKeyMasked ?: "Saved"}",
                                        style = MonoTelemetryStyle,
                                        fontWeight = FontWeight.Medium,
                                        color = semantic.signal,
                                    )
                                }
                            }

                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse("https://build.nvidia.com/explore/discover")),
                                        )
                                    }
                                },
                                shape = CircleShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 44.dp),
                            ) {
                                Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Open build.nvidia.com/explore/discover")
                            }

                            OutlinedTextField(
                                value = apiKeyDraft,
                                onValueChange = { apiKeyDraft = it },
                                label = { Text("NVIDIA NIM API Key (nvapi-...)") },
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

                            if (!apiKeyError.isNullOrBlank()) {
                                Text(
                                    text = apiKeyError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = semantic.errorCoral,
                                )
                            }

                            Button(
                                onClick = { onSaveApiKey(apiKeyDraft) },
                                enabled = !isSavingKey && apiKeyDraft.trim().length >= 12,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 46.dp),
                            ) {
                                if (isSavingKey) {
                                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                } else {
                                    Text("Verify & Save Key")
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (stepIndex > 0) {
                        TextButton(onClick = { stepIndex -= 1 }) {
                            Text("Back")
                        }
                    } else {
                        TextButton(onClick = onFinishTutorial) {
                            Text("Skip")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!isLastStep) {
                            TextButton(onClick = { stepIndex = TutorialPages.lastIndex }) {
                                Text("Jump to API Key")
                            }
                            Button(
                                onClick = { stepIndex += 1 },
                                shape = CircleShape,
                            ) {
                                Text("Next")
                            }
                        } else {
                            OutlinedButton(
                                onClick = onFinishTutorial,
                                shape = CircleShape,
                            ) {
                                Text(if (user?.hasApiKey == true) "Done" else "Skip for Now")
                            }
                        }
                    }
                }
            }
        }
    }
}
