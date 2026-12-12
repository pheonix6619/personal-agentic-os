package com.agenticos.app.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/** Standardized explicit confirmation modal for irreversible / destructive user actions. */
data class DestructiveConfirmationRequest(
    val title: String,
    val explanation: String,
    val reversibleNote: String = "This action cannot be undone.",
    val confirmLabel: String = "Confirm",
    val cancelLabel: String = "Cancel",
    val onConfirm: () -> Unit,
)

@Composable
fun AosDestructiveConfirmDialog(
    request: DestructiveConfirmationRequest?,
    onDismiss: () -> Unit,
) {
    if (request == null) return
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = request.title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Text(
                text = "${request.explanation}\n\n${request.reversibleNote}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(request.cancelLabel)
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                onClick = {
                    val action = request.onConfirm
                    onDismiss()
                    action()
                },
            ) {
                Text(request.confirmLabel)
            }
        },
    )
}
