package com.Hrshd1eux.filemanager.feature.browser.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.Hrshd1eux.filemanager.R
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode

@Composable
fun RenameDialog(
    node: StorageNode,
    onConfirmRename: (newName: String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val initialSelection = if (!node.isDirectory && node.name.contains('.')) {
        val baseLength = node.name.substringBeforeLast('.').length
        TextRange(0, baseLength)
    } else {
        TextRange(0, node.name.length)
    }

    var textFieldValue by remember {
        mutableStateOf(TextFieldValue(text = node.name, selection = initialSelection))
    }

    val forbiddenChars = listOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')
    val trimmed = textFieldValue.text.trim()
    val hasForbiddenChars = forbiddenChars.any { textFieldValue.text.contains(it) }

    val emptyError = stringResource(R.string.rename_error_empty)
    val forbiddenError = stringResource(R.string.rename_error_forbidden)

    val errorMessage = when {
        trimmed.isEmpty() -> emptyError
        hasForbiddenChars -> forbiddenError
        trimmed == node.name -> null
        else -> null
    }

    val isValid = trimmed.isNotEmpty() && !hasForbiddenChars && trimmed != node.name

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 6.dp,
        title = {
            Text(
                text = if (node.isDirectory) stringResource(R.string.rename_dialog_title_folder) else stringResource(R.string.rename_dialog_title_file),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = textFieldValue,
                    onValueChange = { textFieldValue = it },
                    label = { Text(stringResource(R.string.label_name)) },
                    singleLine = true,
                    isError = errorMessage != null && trimmed.isNotEmpty(),
                    supportingText = {
                        if (errorMessage != null) {
                            Text(
                                text = errorMessage,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmRename(trimmed) },
                enabled = isValid,
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(stringResource(R.string.action_rename))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .widthIn(max = 560.dp)
    )
}
