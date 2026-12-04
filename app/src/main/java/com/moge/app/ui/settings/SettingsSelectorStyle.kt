package com.moge.app.ui.settings

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.moge.app.ui.theme.MogeTheme

@Composable
internal fun settingsSelectorColors(): TextFieldColors {
    val stroke = MogeTheme.paper.cardStroke
    val keyin = MogeTheme.keyin
    return OutlinedTextFieldDefaults.colors(
        // The label sits across the outline. Let both the notch and the field show the same card surface.
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        unfocusedBorderColor = when {
            keyin != null -> MaterialTheme.colorScheme.outline
            MogeTheme.frame != null -> stroke
            else -> stroke.copy(alpha = 0.6f)
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExposedDropdownMenuBoxScope.SettingsSelectorMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val density = LocalDensity.current
    val frame = MogeTheme.frame
    val keyin = MogeTheme.keyin
    val stroke = MogeTheme.paper.cardStroke
    ExposedDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        shape = shape,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = if (keyin?.enhanced == true) 0.dp else frame?.dropdownElevation ?: 6.dp,
        modifier = modifier.heightIn(max = 320.dp)
            .border(1.dp, if (frame != null || keyin != null) stroke else stroke.copy(alpha = 0.5f), shape),
    ) {
        // Popup installs platform density. Keep the options in the same scale as the field.
        CompositionLocalProvider(LocalDensity provides density) { content() }
    }
}
