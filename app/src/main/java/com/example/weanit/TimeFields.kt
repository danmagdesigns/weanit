package com.example.weanit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

internal val LocalClockFormat = compositionLocalOf { ClockFormat.HOURS_24 }

@Composable
internal fun TimeFields(
    label: String,
    value: String,
    allowMidnight: Boolean = false,
    onChange: (String) -> Unit
) {
    var hoursOpen by remember { mutableStateOf(false) }
    var presetsOpen by remember { mutableStateOf(false) }
    val hour = value.substringBefore(':')
    val minute = value.substringAfter(':', "")
    val endOfDay = hour == "24"
    val format = LocalClockFormat.current
    val hourLabel = pickerHourLabel(hour.toInt(), format)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(Modifier.weight(1f)) {
                Button({ hoursOpen = true }, Modifier.fillMaxWidth(), contentPadding = PaddingValues(4.dp)) {
                    Text("Hour ${if (format == ClockFormat.HOURS_24) hour else hourLabel.substringBefore(' ')}")
                }
                DropdownMenu(hoursOpen, { hoursOpen = false }, Modifier.heightIn(max = 280.dp)) {
                    for (option in 0..(if (allowMidnight) 24 else 23)) {
                        val text = option.toString().padStart(2, '0')
                        DropdownMenuItem(
                            text = { Text(pickerHourLabel(option, format)) },
                            onClick = {
                                onChange("$text:${if (option == 24) "00" else minute}")
                                hoursOpen = false
                            }
                        )
                    }
                }
            }
            Text(":")
            Box(Modifier.weight(1.25f)) {
                OutlinedTextField(
                    value = minute,
                    onValueChange = { if (it.length <= 2 && it.all { digit -> digit in '0'..'9' }) onChange("$hour:$it") },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Minutes") },
                    enabled = !endOfDay,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    trailingIcon = {
                        IconButton(
                            onClick = { presetsOpen = true },
                            enabled = !endOfDay,
                            modifier = Modifier.semantics { contentDescription = "Minute presets" }
                        ) { Text("▾") }
                    }
                )
                DropdownMenu(presetsOpen, { presetsOpen = false }, Modifier.heightIn(max = 280.dp)) {
                    for (option in 0..55 step 5) {
                        val text = option.toString().padStart(2, '0')
                        DropdownMenuItem(text = { Text(text) }, onClick = {
                            onChange("$hour:$text")
                            presetsOpen = false
                        })
                    }
                }
            }
            if (format == ClockFormat.HOURS_12) {
                Text(hourLabel.substringAfter(' ').substringBefore(' '))
            }
        }
        if (endOfDay && format == ClockFormat.HOURS_12) Body("Midnight at the end of the day")
    }
}

private fun pickerHourLabel(hour: Int, format: ClockFormat): String = when {
    format == ClockFormat.HOURS_24 -> if (hour == 24) "24 (midnight)" else hour.toString().padStart(2, '0')
    hour == 24 -> "12 AM (next day)"
    else -> "${(hour + 11) % 12 + 1} ${if (hour < 12) "AM" else "PM"}"
}

internal fun parseTimeField(value: String): Int? {
    val minute = value.substringAfter(':', "")
    if (minute.isEmpty()) return null
    return parseTime("${value.substringBefore(':')}:${minute.padStart(2, '0')}")
}
