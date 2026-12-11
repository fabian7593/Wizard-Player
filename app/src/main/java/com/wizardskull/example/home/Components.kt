package com.wizardskull.example.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wizardskull.example.ui.theme.ControlGreen
import com.wizardskull.example.ui.theme.MistGreen
import com.wizardskull.example.ui.theme.NecroGreen
import com.wizardskull.example.ui.theme.OutlineGreen
import com.wizardskull.example.ui.theme.SkullGreen
import com.wizardskull.example.ui.theme.SpiritWhite
import com.wizardskull.example.ui.theme.VoidBlack

val CardShape = RoundedCornerShape(20.dp)
val RowShape = RoundedCornerShape(12.dp)
val PillShape = RoundedCornerShape(percent = 50)

/** One value of a setting and the text that names it. */
data class Option<out T>(val value: T, val label: String)

/**
 * The look every control shares: necro green while it has the focus (TV remote or keyboard),
 * hat green when it is the chosen one, [rest] otherwise.
 */
@Composable
private fun controlColors(isFocused: Boolean, isSelected: Boolean, rest: Color): Pair<Color, Color> {
    val container by animateColorAsState(
        when {
            isFocused -> NecroGreen
            isSelected -> SkullGreen
            else -> rest
        },
        label = "container"
    )
    return container to if (isFocused) VoidBlack else SpiritWhite
}

/** A group of settings with its title. */
@Composable
fun SettingsCard(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, OutlineGreen, CardShape)
            .padding(vertical = 12.dp, horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = NecroGreen,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 4.dp)
            )
        }
        content()
    }
}

/** On or off: the whole row is the control. */
@Composable
fun SwitchRow(
    title: String,
    description: String,
    isChecked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    isEnabled: Boolean = true
) {
    val interactions = remember { MutableInteractionSource() }
    val isFocused by interactions.collectIsFocusedAsState()
    val (container, content) = controlColors(isFocused, isSelected = false, rest = Color.Transparent)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RowShape)
            .background(container)
            .toggleable(
                value = isChecked,
                interactionSource = interactions,
                indication = ripple(),
                enabled = isEnabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SettingTexts(
            title = title,
            description = description,
            titleColor = if (isEnabled) content else content.copy(alpha = 0.4f),
            isFocused = isFocused,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = isChecked,
            onCheckedChange = null,
            enabled = isEnabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = if (isFocused) VoidBlack else NecroGreen,
                checkedThumbColor = if (isFocused) NecroGreen else VoidBlack,
                uncheckedTrackColor = if (isFocused) NecroGreen else ControlGreen,
                uncheckedThumbColor = if (isFocused) VoidBlack else MistGreen,
                uncheckedBorderColor = if (isFocused) VoidBlack else OutlineGreen
            )
        )
    }
}

/** One of a few values, all in sight: no menu to open. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChoiceRow(
    title: String,
    description: String,
    options: List<Option<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SettingTexts(title = title, description = description)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { option ->
                OptionChip(
                    label = option.label,
                    isSelected = option.value == selected,
                    onClick = { onSelect(option.value) }
                )
            }
        }
    }
}

/** One of a few colors. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorRow(
    title: String,
    description: String,
    colors: List<Int>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SettingTexts(title = title, description = description)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            colors.forEach { color ->
                ColorSwatch(
                    // Without its alpha: what matters here is telling the colors apart
                    color = Color(color).copy(alpha = 1f),
                    name = "#%06X".format(color and 0xFFFFFF),
                    isSelected = color == selected,
                    onClick = { onSelect(color) }
                )
            }
        }
    }
}

@Composable
private fun SettingTexts(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    titleColor: Color = SpiritWhite,
    isFocused: Boolean = false
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(text = title, style = MaterialTheme.typography.bodyLarge, color = titleColor)
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isFocused) VoidBlack.copy(alpha = 0.75f) else MistGreen
        )
    }
}

@Composable
fun OptionChip(label: String, isSelected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interactions = remember { MutableInteractionSource() }
    val isFocused by interactions.collectIsFocusedAsState()
    val (container, content) = controlColors(isFocused, isSelected, rest = ControlGreen)
    Row(
        modifier = modifier
            .heightIn(min = 40.dp)
            .clip(PillShape)
            .background(container)
            .selectable(
                selected = isSelected,
                interactionSource = interactions,
                indication = ripple(),
                role = Role.RadioButton,
                onClick = onClick
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (isSelected) {
            Icon(Icons.Default.Check, contentDescription = null, tint = content, modifier = Modifier.size(16.dp))
        }
        Text(text = label, style = MaterialTheme.typography.labelLarge, color = content)
    }
}

@Composable
private fun ColorSwatch(color: Color, name: String, isSelected: Boolean, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val isFocused by interactions.collectIsFocusedAsState()
    Box(
        modifier = Modifier
            .size(44.dp)
            .border(
                width = if (isFocused) 3.dp else 1.dp,
                color = if (isFocused) SpiritWhite else OutlineGreen,
                shape = CircleShape
            )
            .padding(6.dp)
            .clip(CircleShape)
            .background(color)
            .selectable(
                selected = isSelected,
                interactionSource = interactions,
                indication = ripple(),
                role = Role.RadioButton,
                onClick = onClick
            )
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center
    ) {
        if (isSelected) {
            Icon(
                Icons.Default.Check,
                contentDescription = null,
                tint = if (color.luminance() > 0.4f) VoidBlack else SpiritWhite,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/** A button. [isPrimary] is the one that matters on the screen. */
@Composable
fun WizardButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    isPrimary: Boolean = false,
    isEnabled: Boolean = true
) {
    val interactions = remember { MutableInteractionSource() }
    val isFocused by interactions.collectIsFocusedAsState()
    // The primary one is already green: its focus is a white ring around it
    val container = when {
        !isEnabled -> ControlGreen
        isPrimary || isFocused -> NecroGreen
        else -> ControlGreen
    }
    val content = when {
        !isEnabled -> MistGreen
        isPrimary || isFocused -> VoidBlack
        else -> SpiritWhite
    }
    Row(
        modifier = modifier
            .heightIn(min = if (isPrimary) 52.dp else 44.dp)
            .border(
                width = 3.dp,
                color = if (isPrimary && isFocused) SpiritWhite else Color.Transparent,
                shape = PillShape
            )
            .padding(if (isPrimary) 5.dp else 0.dp)
            .clip(PillShape)
            .background(container)
            .clickable(
                interactionSource = interactions,
                indication = ripple(),
                enabled = isEnabled,
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** A round button with only an icon. */
@Composable
fun WizardIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactions = remember { MutableInteractionSource() }
    val isFocused by interactions.collectIsFocusedAsState()
    val (container, content) = controlColors(isFocused, isSelected = false, rest = Color.Transparent)
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(container)
            .clickable(
                interactionSource = interactions,
                indication = ripple(),
                role = Role.Button,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = content, modifier = Modifier.size(22.dp))
    }
}

/** A row that is one big button, such as a section or a video. */
@Composable
fun SelectableRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false,
    content: @Composable RowScope.(isFocused: Boolean) -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    val isFocused by interactions.collectIsFocusedAsState()
    val (container, contentColor) = controlColors(isFocused, isSelected, rest = Color.Transparent)
    Row(
        modifier = modifier
            .clip(RowShape)
            .background(container)
            .selectable(
                selected = isSelected,
                interactionSource = interactions,
                indication = ripple(),
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) { content(isFocused) }
    }
}
