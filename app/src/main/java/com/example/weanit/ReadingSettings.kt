package com.example.weanit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlin.math.roundToInt
import androidx.compose.ui.unit.dp
import com.example.weanit.ui.theme.WeanItTheme
import com.example.weanit.ui.theme.dyslexiaFontFamily

internal enum class ReadingBackground(val label: String, val color: Color) {
    YELLOW("Pale yellow", Color(0xFFF9EFC9)),
    PINK("Pale pink", Color(0xFFF9E3EC)),
    BLUE("Pale blue", Color(0xFFE2EFF8)),
    GREEN("Pale green", Color(0xFFE6F2DC)),
    PURPLE("Pale purple", Color(0xFFEDE4F6))
}

internal enum class ReadingInk(val label: String, val color: Color) {
    NAVY("Navy blue", Color(0xFF182D50)),
    CHARCOAL("Charcoal", Color(0xFF242424)),
    // Contrast is at least 8.9 to 1 on every pale background, above the 7 to 1 accessibility (AAA) level.
    DARK_GREEN("Dark green", Color(0xFF14452F))
}

/** Text size on top of the phone's own setting. Game play areas are not affected. */
internal enum class TextSize(val label: String, val scale: Float) {
    STANDARD("Standard", 1f),
    LARGE("Large", 1.15f),
    EXTRA_LARGE("Extra large", 1.3f),
    LARGEST("Largest", 1.5f);

    val description: String get() = "$label · ${(scale * 100).roundToInt()}%"
}

/**
 * Dyslexia Mode fonts, bundled with the app so they look the same on every phone.
 * Every font here must have a single-storey lowercase a, which is the point of this mode.
 * Keep the entries in alphabetical order: the list in R&VA shows them in this order.
 */
internal enum class DyslexiaFont(val label: String, val detail: String) {
    ANDIKA("Andika", "Clear, plain letters designed for new readers, with I, l and 1 easy to tell apart."),
    COMIC_NEUE("Comic Neue", "Rounded, friendly letters in the style of Comic Sans, with a simple lowercase a."),
    LEXEND("Lexend", "Wide, open letters designed to make reading easier.")
}

/**
 * Extra space between letters, and between lines. Dyslexia guidance recommends roughly 1.5 line spacing.
 * Android has no separate word spacing, so letter spacing stays moderate to keep words easy to tell apart.
 */
internal enum class LetterSpacing(val label: String, val letterEm: Float, val lineHeightEm: Float?) {
    STANDARD("Standard", 0f, null),
    WIDE("Wide", 0.05f, 1.5f),
    WIDER("Wider", 0.1f, 1.6f),
    WIDEST("Widest", 0.15f, 1.7f)
}

internal data class ReadingPreferences(
    val dyslexiaMode: Boolean = false,
    val visualAidMode: Boolean = false,
    val background: ReadingBackground = ReadingBackground.YELLOW,
    val ink: ReadingInk = ReadingInk.NAVY,
    val textSize: TextSize = TextSize.STANDARD,
    val dyslexiaFont: DyslexiaFont = DyslexiaFont.COMIC_NEUE,
    val letterSpacing: LetterSpacing = LetterSpacing.STANDARD
)

@Composable
internal fun ReadingSettings(
    current: ReadingPreferences,
    dark: Boolean,
    theme: AccentTheme,
    cancel: () -> Unit,
    apply: (ReadingPreferences) -> Unit
) {
    var dyslexiaMode by rememberSaveable { mutableStateOf(current.dyslexiaMode) }
    var visualAidMode by rememberSaveable { mutableStateOf(current.visualAidMode) }
    var background by rememberSaveable { mutableStateOf(current.background) }
    var ink by rememberSaveable { mutableStateOf(current.ink) }
    var textSize by rememberSaveable { mutableStateOf(current.textSize) }
    var choosingSize by rememberSaveable { mutableStateOf(false) }
    var dyslexiaFont by rememberSaveable { mutableStateOf(current.dyslexiaFont) }
    var letterSpacing by rememberSaveable { mutableStateOf(current.letterSpacing) }
    var choosingSpacing by rememberSaveable { mutableStateOf(false) }
    val draft = ReadingPreferences(dyslexiaMode, visualAidMode, background, ink, textSize, dyslexiaFont, letterSpacing)
    BackHandler(choosingSize || choosingSpacing) {
        choosingSize = false
        choosingSpacing = false
    }

    WeanItTheme(dark, theme, draft) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    if (choosingSize) Screen {
                        TextSizePicker(textSize) { textSize = it }
                        Secondary("Done") { choosingSize = false }
                    } else if (choosingSpacing) Screen {
                        LetterSpacingPicker(letterSpacing) { letterSpacing = it }
                        Secondary("Done") { choosingSpacing = false }
                    } else Screen {
                        Header("Reading and visual accessibility")
                        Panel {
                            ReadingToggle("Dyslexia Mode", dyslexiaMode) { dyslexiaMode = it }
                            Body("Use a font chosen to make letters easier to tell apart.")
                            if (dyslexiaMode) {
                                Text("Font", style = MaterialTheme.typography.labelLarge)
                                DyslexiaFont.entries.forEach { option ->
                                    // Each option is written in its own font so it can be compared before choosing.
                                    Choice(option.label, option == dyslexiaFont, dyslexiaFontFamily(option)) { dyslexiaFont = option }
                                }
                                Body(dyslexiaFont.detail)
                            }
                            ReadingToggle("Visual Aid Mode", visualAidMode) { visualAidMode = it }
                            Body("Use a pale background and your chosen text colour.")
                            if (visualAidMode) {
                                ReadingMenu("Background", background, ReadingBackground.entries, { it.label }) {
                                    background = it
                                }
                                ReadingMenu("Text colour", ink, ReadingInk.entries, { it.label }) {
                                    ink = it
                                }
                            }
                        }
                        Panel {
                            CenteredHeading("Text size", MaterialTheme.typography.titleMedium)
                            Body("Current · ${textSize.description}")
                            Secondary("Change text size") { choosingSize = true }
                        }
                        Panel {
                            CenteredHeading("Letter spacing", MaterialTheme.typography.titleMedium)
                            Body("Current · ${letterSpacing.label}")
                            Secondary("Change letter spacing") { choosingSpacing = true }
                        }
                        Panel {
                            CenteredHeading("Live preview", MaterialTheme.typography.titleMedium)
                            Body("Take a moment to pause and check how your day is going.")
                        }
                    }
                }
                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(cancel, Modifier.weight(1f)) { Text("Cancel") }
                    Button({ apply(draft) }, Modifier.weight(1f)) { Text("Apply") }
                }
            }
        }
    }
}

/**
 * Slider for text size. The whole screen is drawn at the chosen size, so moving the slider is a live preview.
 * The slider comes first so text growing below it never moves it out from under your finger.
 */
@Composable
private fun TextSizePicker(selected: TextSize, change: (TextSize) -> Unit) {
    Panel {
        Slider(
            value = selected.ordinal.toFloat(),
            onValueChange = { change(TextSize.entries[it.roundToInt().coerceIn(0, TextSize.entries.lastIndex)]) },
            valueRange = 0f..TextSize.entries.lastIndex.toFloat(),
            steps = TextSize.entries.size - 2,
            modifier = Modifier.semantics { stateDescription = selected.description }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Body("Smaller")
            Body("Bigger")
        }
        CenteredHeading("Text size · ${selected.description}", MaterialTheme.typography.titleMedium)
        Body("Slide to see each size. Tap Apply at the bottom to keep it. Games keep their normal size.")
    }
    ReadingPreview()
}

/** Slider for letter and line spacing, laid out like the text size picker, with the same live preview. */
@Composable
private fun LetterSpacingPicker(selected: LetterSpacing, change: (LetterSpacing) -> Unit) {
    Panel {
        Slider(
            value = selected.ordinal.toFloat(),
            onValueChange = { change(LetterSpacing.entries[it.roundToInt().coerceIn(0, LetterSpacing.entries.lastIndex)]) },
            valueRange = 0f..LetterSpacing.entries.lastIndex.toFloat(),
            steps = LetterSpacing.entries.size - 2,
            modifier = Modifier.semantics {
                contentDescription = "Letter spacing"
                stateDescription = selected.label
            }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Body("Closer")
            Body("Wider")
        }
        CenteredHeading("Letter spacing · ${selected.label}", MaterialTheme.typography.titleMedium)
        Body("Adds space between letters and between lines. Slide to see each level, then tap Apply at the bottom to keep it. Games keep their normal spacing.")
    }
    ReadingPreview()
}

@Composable
private fun ReadingPreview() {
    Panel {
        CenteredHeading("Preview", MaterialTheme.typography.titleMedium)
        SummaryFigures(listOf(SummaryValue("Sessions", "1/4"), SummaryValue("Left today", "3"),
            SummaryValue("Next suggested", "14:30", small = true)))
        Body("Take a moment to pause and check how your day is going. Each small step is progress.")
        Primary("Example button") {}
    }
}

@Composable
private fun ReadingToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        // a11y: the row around it is the toggle and reads the label
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
private fun <T> ReadingMenu(
    title: String,
    selected: T,
    options: List<T>,
    label: (T) -> String,
    select: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(title, style = MaterialTheme.typography.labelLarge)
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth()
            ) { Text(label(selected)) }
            DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    DropdownMenuItem(text = { Text(label(option)) }, onClick = {
                        select(option)
                        expanded = false
                    })
                }
            }
        }
    }
}
