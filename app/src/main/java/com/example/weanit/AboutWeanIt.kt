package com.example.weanit

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign

@Composable
internal fun AboutWeanIt(back: () -> Unit) {
    val context = LocalContext.current
    val version = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
    Screen {
        PlainAction("Back", back)
        Header("About Wean It")
        Panel {
            CenteredHeading("Created by DMagStudio", MaterialTheme.typography.titleLarge)
            Body(
                "Wean It started when DMagStudio wanted to quit Nicotine Pouches by keeping track of what was left and weaning off them a little at a time.\n" +
                    "That's where the name \"Wean It\" came from.\n" +
                    "DMagStudio built this app to share the same tools to hopefully wean off their own habits."
            )
            Body("Wean It will always be completely free, with no ads, paid features or subscriptions.")
        }
        Panel {
            CenteredHeading("Fonts", MaterialTheme.typography.titleMedium)
            Body("Andika · Copyright 2004-2022 SIL International")
            Body("Comic Neue · Copyright 2014 The Comic Neue Project Authors")
            Body("Lexend · Copyright 2018 The Lexend Project Authors")
            Body("Manrope · Copyright 2018 The Manrope Project Authors")
            Body("All fonts are used under the SIL Open Font License, Version 1.1. The licence texts are included with the app.")
        }
        version?.let {
            Text(
                "Version v$it",
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center
            )
        }
    }
}
