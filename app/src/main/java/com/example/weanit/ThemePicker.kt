package com.example.weanit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.weanit.ui.theme.WeanItTheme

internal enum class AccentTheme(val label: String, val color: Color) {
    DEFAULT("Default mint", Color(0xFF65DFC2)),
    PINK("Pink", Color(0xFFF28EBB)),
    PURPLE("Purple", Color(0xFFA785E9)),
    BABY_BLUE("Baby blue", Color(0xFFA5D9F5)),
    BLUE("Blue", Color(0xFF376FCC)),
    NAVY_BLUE("Navy blue", Color(0xFF234576)),
    ORANGE("Orange", Color(0xFFF39B50)),
    SAGE("Sage green", Color(0xFF9DBE89)),
    GOLD("Gold", Color(0xFFE4B85E)),
    BLACK("Black", Color(0xFF272A30)),
    WHITE("White", Color(0xFFEDEFF3))
}

@Composable
internal fun ThemePicker(
    current: AccentTheme,
    dark: Boolean,
    reading: ReadingPreferences,
    cancel: () -> Unit,
    applyTheme: (AccentTheme) -> Unit
) {
    var draft by rememberSaveable { mutableStateOf(current) }
    WeanItTheme(dark, draft, reading) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    Screen {
                        Header("Choose theme")
                        Panel {
                            ThemeMenu(draft) { draft = it }
                            TextButton(onClick = { draft = AccentTheme.DEFAULT }) {
                                Text("Reset to default", color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                        ThemePreview()
                    }
                }
                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(cancel, Modifier.weight(1f)) {
                        Text("Cancel", color = MaterialTheme.colorScheme.onSurface)
                    }
                    Button({ applyTheme(draft) }, Modifier.weight(1f)) { Text("Apply theme") }
                }
            }
        }
    }
}

@Composable
private fun ThemeMenu(selected: AccentTheme, select: (AccentTheme) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            ThemeSwatch(selected)
            Spacer(Modifier.width(8.dp))
            Text(selected.label, color = colors.onSurface, modifier = Modifier.weight(1f))
            Text("▾", color = colors.onSurface)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 360.dp)
        ) {
            AccentTheme.entries.forEach { theme ->
                DropdownMenuItem(
                    text = { Text(theme.label) },
                    leadingIcon = { ThemeSwatch(theme) },
                    trailingIcon = if (theme == selected) ({ Text("✓") }) else null,
                    onClick = {
                        select(theme)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun ThemeSwatch(theme: AccentTheme) {
    Surface(
        modifier = Modifier.size(16.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = theme.color,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {}
}

@Composable
private fun ThemePreview() {
    var intensity by rememberSaveable { mutableFloatStateOf(6f) }
    var triggerSelected by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Panel {
        CenteredHeading("Live preview", MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceVariant,
                contentColor = colors.onSurfaceVariant) {
                Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) { Text("1") }
            }
            Body("Adaptive checklist")
        }
        LinearProgressIndicator(progress = { 0.6f }, modifier = Modifier.fillMaxWidth())
        Primary("Pouch and stock settings") {}
        Body("Craving intensity · ${intensity.toInt()}/10")
        Slider(value = intensity, onValueChange = { intensity = it }, valueRange = 0f..10f, steps = 9,
            modifier = Modifier.semantics { contentDescription = "Craving intensity preview" })
        Body("Main craving trigger")
        Choice("Habit or routine", triggerSelected) { triggerSelected = !triggerSelected }
    }
}
