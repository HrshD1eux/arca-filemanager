package com.Hrshd1eux.filemanager.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Shared Switch color tokens with explicit high-contrast checked and unchecked states
 * across Light, Dark, and Dynamic Material You color schemes.
 */
object ArcaSwitchDefaults {

    @Composable
    fun colors(
        checkedTrackColor: Color = MaterialTheme.colorScheme.primary,
        checkedThumbColor: Color = MaterialTheme.colorScheme.onPrimary
    ): SwitchColors = SwitchDefaults.colors(
        checkedThumbColor = checkedThumbColor,
        checkedTrackColor = checkedTrackColor,
        checkedBorderColor = checkedTrackColor,
        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
        uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        uncheckedBorderColor = MaterialTheme.colorScheme.outline,
        disabledCheckedThumbColor = checkedThumbColor.copy(alpha = 0.6f),
        disabledCheckedTrackColor = checkedTrackColor.copy(alpha = 0.35f),
        disabledCheckedBorderColor = checkedTrackColor.copy(alpha = 0.35f),
        disabledUncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
        disabledUncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f),
        disabledUncheckedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.38f)
    )
}
