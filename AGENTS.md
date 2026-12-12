# Wean It

For each app update, increment both `versionCode` and `versionName` in `app/build.gradle.kts`. Use a patch bump for routine updates unless a different release version is requested. The About screen reads the installed app version.

When adding habit features, make them available to users with existing plans as well as during onboarding. Preserve their saved logs and plan settings unless they choose to edit them.

For major optional habit changes, add a one-time update offer for affected existing plans and a permanent entry point after dismissal. Applying an offer must copy only the fields needed for that feature and preserve the existing habit, check-ins, streaks, and earned achievements.
For every game with a high score, use the shared GameRecordCelebration on the results screen. Capture the saved best at the start of the run, before any score checkpoints, and pass the game mute setting when it has one.

## Accessibility (TalkBack)

Every new screen, section or control must work with TalkBack, without changing how it looks.
- Use the shared pieces where possible: Header and CenteredHeading are read as headings, Choice says "selected", Primary, Secondary, PlainAction and Body read their text, and SummaryFigures reads "label, value" (use announce = true for the main count that changes after logging).
- Anything that is not plain text or a standard button needs something for TalkBack to read: an Icon or Image needs a contentDescription, a Slider or Switch needs a contentDescription (and stateDescription for the value), a tap area needs an onClickLabel, and custom drawings or grouped items need a semantics block. Use clearAndSetSemantics with one clear description when several bits of text form one item (e.g. "2. 14:30. Suggested, locked").
- Purely decorative drawings and game play areas need a comment starting "// a11y:" that says why they are not read.
- Text containing " · " separators is read with pauses automatically through Body, CenteredHeading, Primary and Choice; use Modifier.spoken(text) for any other Text with separators.
- AccessibilityRulesTest (unit tests) fails when a new Image, Icon, Canvas, Slider, Switch, clickable or pointerInput has none of the above. Fix the code rather than weakening the test.
- Game play areas keep their normal look and size; only their menus, scores, buttons and results need to be readable.

## Same features for every habit

Every habit (nicotine pouches, tobacco, weed, vaping and alcohol) must have the same set of features, each worded and measured for that habit. When a feature is added or changed for one habit, add or change it for all of them in the same update. Examples: late-night days, the missed-day flow, Daily Review editing, the summary and target buttons, the daily wellbeing check-in (craving and trigger), stock and money, and goals. Shared pieces (CarriedOverPanel, MissedDayEditor, DailyWellbeing, TodayGoals, WeeklyGoalsPanel, StatBoxes, SummaryFigures) exist so habits cannot drift apart; use them rather than writing habit-specific copies. Only leave a habit out where the feature genuinely cannot apply, and say why in a code comment.

Goals (Goals.kt) are the same three daily goals (spacing, stay within cap, later first use) and the same weekly goals for every habit. Targets always come from the user's own plan (Tracker.dailyTargets), never fixed numbers; alcohol uses the drinking goals the user sets. Goals tick themselves from what is logged.
