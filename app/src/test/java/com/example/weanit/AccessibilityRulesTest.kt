package com.example.weanit

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Keeps TalkBack support from slipping as new screens and buttons are added.
 *
 * Any picture, custom drawing, slider, switch, tap area or drag area must say what TalkBack should read,
 * within a few lines of where it is created: a contentDescription, stateDescription, onClickLabel or
 * semantics block. Something purely decorative, or a game play area, needs a comment starting
 * "a11y:" that says why it is not read. Text, Button, Choice, Primary, Secondary, Panel and the
 * headings are accessible already and need nothing extra.
 */
class AccessibilityRulesTest {
    private val triggers = mapOf(
        "picture (Image)" to Regex("""(?<![A-Za-z_])Image\("""),
        "icon (Icon)" to Regex("""(?<![A-Za-z_])Icon\("""),
        "custom drawing (Canvas)" to Regex("""(?<![A-Za-z_])Canvas\("""),
        "slider" to Regex("""(?<![A-Za-z_])Slider\("""),
        "switch" to Regex("""(?<![A-Za-z_])Switch\("""),
        "tap area (clickable)" to Regex("""\.clickable\b"""),
        "touch area (pointerInput)" to Regex("""\.pointerInput\(""")
    )
    private val labelled = listOf(
        "semantics", "contentDescription = \"", "contentDescription = if", "onClickLabel",
        "stateDescription", "toggleable", "a11y:"
    )

    private fun sources(): List<File> {
        val root = listOf(File("src/main/java"), File("app/src/main/java")).firstOrNull { it.isDirectory }
            ?: error("Could not find the app source folder from ${File(".").absolutePath}")
        return root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    @Test fun everyNonTextElementTellsTalkBackWhatItIs() {
        val problems = mutableListOf<String>()
        sources().forEach { file ->
            val lines = file.readLines()
            lines.forEachIndexed { index, line ->
                val code = line.trim()
                if (code.startsWith("import") || code.startsWith("//") || code.startsWith("*")) return@forEachIndexed
                val window = lines.subList(maxOf(0, index - 3), minOf(lines.size, index + 9)).joinToString("\n")
                triggers.forEach { (name, pattern) ->
                    // Image(bitmap, "Description", ...) passes its description second.
                    val describedImage = name.startsWith("picture") && Regex("""Image\([^,]+,\s*"""").containsMatchIn(line)
                    if (pattern.containsMatchIn(line) && !describedImage && labelled.none { it in window }) {
                        problems += "${file.name}:${index + 1} $name has nothing for TalkBack to read: $code"
                    }
                }
                val previous = lines.getOrNull(index - 1).orEmpty()
                if ("contentDescription = null" in line && "a11y:" !in line && "a11y:" !in previous) {
                    problems += "${file.name}:${index + 1} contentDescription = null needs an \"a11y:\" comment saying why: $code"
                }
            }
        }
        assertTrue(
            "TalkBack check failed. Add a contentDescription, stateDescription, onClickLabel or semantics block, " +
                "or an \"// a11y: ...\" comment for decorative items and game play areas:\n" + problems.joinToString("\n"),
            problems.isEmpty()
        )
    }

    @Test fun checkerSpotsAMissingLabel() {
        val unlabelled = "        Canvas(Modifier.size(20.dp)) {"
        val window = listOf("Column {", unlabelled, "}").joinToString("\n")
        assertTrue(triggers.getValue("custom drawing (Canvas)").containsMatchIn(unlabelled) && labelled.none { it in window })
    }
}
