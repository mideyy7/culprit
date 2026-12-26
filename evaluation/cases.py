"""The changes the evaluation makes to the three apps.

Practice cases were used while building Culprit, to choose its limits. They are never part of the
results. Final cases were written before Culprit was first run on them.

`composable` is the one a correct report should name as the likely cause. `probe` is where the
independent check goes: a string of code that a slowdown makes run more often. It is counted without
Culprit, in a separate build. See evaluate.py.
"""
from dataclasses import dataclass, field

DEVCORE = "app/src/main/java/com/devclaw/dashboard/ui/"
MEETSPOT = "app/src/main/java/com/meetspot/app/ui/"
JETCHAT = "app/src/main/java/com/example/compose/jetchat/"


@dataclass
class Case:
    id: str
    app: str
    what: str
    edits: list  # (file, old text, new text). The old text must appear exactly once.
    slowdown: str = ""  # Kind of slowdown, or empty for a harmless change.
    scenario: str = ""
    composable: str = ""
    probe: tuple = ()  # (file, text that starts the body to count)
    practice: bool = False
    new_files: dict = field(default_factory=dict)


RUNS = DEVCORE + "screens/RunsScreen.kt"
RUN_CARD = DEVCORE + "components/RunCard.kt"
TERMINAL = DEVCORE + "components/AgentTerminal.kt"
PLAN = DEVCORE + "components/PlanCard.kt"
NEW_TASK = DEVCORE + "screens/NewTaskScreen.kt"
REPOS = DEVCORE + "screens/RepositoriesScreen.kt"
BADGE = DEVCORE + "components/StatusBadge.kt"
FIND = MEETSPOT + "screens/FindScreen.kt"
RESULTS = MEETSPOT + "components/ResultsPanel.kt"
DATE = MEETSPOT + "components/DateTimeField.kt"
CONVERSATION = JETCHAT + "conversation/Conversation.kt"
INPUT = JETCHAT + "conversation/UserInput.kt"
FORMATTER = JETCHAT + "conversation/MessageFormatter.kt"

STATE_HIGH = "state read too high"
NEW_OBJECT = "new object every time"
MISSING_KEY = "missing list keys"
SCROLL = "scroll position read directly"
LOST = "content thrown away"
NO_REMEMBER = "missing remember"
SLOW_WORK = "slow work in composition"

LOG_ROW = "private fun LogRow(event: RunEvent) {"
PLACE_CARD = "private fun PlaceCard(rank: Int, place: PlaceRecommendation, participantNames: List<String>, modifier: Modifier = Modifier) {"

PRACTICE = [
    Case(
        "practice-log-row", "devcore", "Number each log row by its place in the whole list",
        [
            (TERMINAL, "event -> LogRow(event) }", "event -> LogRow(event, events) }"),
            (TERMINAL, LOG_ROW, "private fun LogRow(event: RunEvent, events: List<RunEvent>) {"),
            (TERMINAL, "            event.message,", '            "${events.indexOf(event) + 1}. ${event.message}",'),
        ],
        STATE_HIGH, "terminal_events", "LogRow",
        (TERMINAL, "    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {\n        Text(\n            formatTime(event.createdAt)"), practice=True,
    ),
    Case(
        "practice-unused", "devcore", "Pass the whole list to each log row without using it",
        [
            (TERMINAL, "event -> LogRow(event) }", "event -> LogRow(event, events) }"),
            (TERMINAL, LOG_ROW, "private fun LogRow(event: RunEvent, events: List<RunEvent>) {"),
        ],
        practice=True,
    ),
    Case(
        "practice-text", "meetspot", "Reword the results heading",
        [(RESULTS, '"Your meeting spots"', '"Where to meet"')], practice=True,
    ),
    Case(
        "practice-same", "jetchat", "Change a comment only",
        [(CONVERSATION, "// Channel name\n", "// Name of the channel\n")], practice=True,
    ),
]

SLOWDOWNS = [
    Case(
        "s01", "devcore", "Give every run card a new style object",
        [
            (RUNS, "    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {\n",
             "    val style = RunCardStyle(maxLines = 2)\n    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {\n"),
            (RUNS, "RunCard(run = run, onClick = { onOpenRun(run.id) })",
             "RunCard(run = run, onClick = { onOpenRun(run.id) }, style = style)"),
            (RUNS, "import com.devclaw.dashboard.ui.components.RunCard\n",
             "import com.devclaw.dashboard.ui.components.RunCard\nimport com.devclaw.dashboard.ui.components.RunCardStyle\n"),
            (RUN_CARD, "fun RunCard(run: TaskRunSummary, onClick: () -> Unit, modifier: Modifier = Modifier) {",
             "fun RunCard(run: TaskRunSummary, onClick: () -> Unit, modifier: Modifier = Modifier, style: RunCardStyle = DefaultRunCard) {"),
            (RUN_CARD, "maxLines = 2,", "maxLines = style.maxLines,"),
            (RUN_CARD, "/** Mirrors apps/dashboard/src/components/RunCard.tsx. */",
             "class RunCardStyle(val maxLines: Int)\n\nprivate val DefaultRunCard = RunCardStyle(2)\n\n/** Mirrors apps/dashboard/src/components/RunCard.tsx. */"),
        ],
        NEW_OBJECT, "runs_filter", "RunCard", (RUN_CARD, "    Column(\n        modifier = modifier\n"),
    ),
    Case(
        "s02", "devcore", "Drop the keys from the runs list",
        [(RUNS, "items(uiState.filtered, key = { it.id }) { run ->", "items(uiState.filtered) { run ->")],
        MISSING_KEY, "runs_filter", "RunCard", (RUN_CARD, "    Column(\n        modifier = modifier\n"),
    ),
    Case(
        "s03", "devcore", "Work out whether the refinement is empty at the top of the plan card",
        [
            (PLAN, "    val scope = rememberCoroutineScope()\n",
             "    val scope = rememberCoroutineScope()\n    val canSubmit = refinement.isNotBlank()\n"),
            (PLAN, "enabled = loading == null && refinement.isNotBlank(),", "enabled = loading == null && canSubmit,"),
        ],
        STATE_HIGH, "plan_refine", "PlanCard", (PLAN, "    val scope = rememberCoroutineScope()\n"),
    ),
    Case(
        "s04", "devcore", "Show the position in the runs heading, read straight from the scroll state",
        [
            (RUNS, "    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {\n",
             "    val listState = rememberLazyListState()\n    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {\n"),
            (RUNS, 'Text("All task runs and their current status.",',
             'Text("From number ${listState.firstVisibleItemIndex + 1}.",'),
            (RUNS, "LazyColumn(verticalArrangement", "LazyColumn(state = listState, verticalArrangement"),
            (RUNS, "import androidx.compose.foundation.lazy.items\n",
             "import androidx.compose.foundation.lazy.items\nimport androidx.compose.foundation.lazy.rememberLazyListState\n"),
        ],
        SCROLL, "runs_scroll", "RunsScreen", (RUNS, "    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {\n"),
    ),
    Case(
        "s05", "devcore", "Drop the keys from the repositories list",
        [(REPOS, "items(uiState.filtered, key = { it.fullName }) { repo ->", "items(uiState.filtered) { repo ->")],
        MISSING_KEY, "repos_search", "RepositoriesScreen",
        (REPOS, "                    val isLinked = repo.fullName == uiState.linkedRepo\n"),
    ),
    Case(
        "s06", "devcore", "Give the summary line a new style object",
        [
            (TERMINAL, 'SummaryLine("BRANCH", effectiveBranch, Teal400)',
             'SummaryLine("BRANCH", effectiveBranch, Teal400, SummaryStyle(9))'),
            (TERMINAL, "private fun SummaryLine(label: String, value: String, color: Color) {",
             "private fun SummaryLine(label: String, value: String, color: Color, style: SummaryStyle = DefaultSummary) {"),
            (TERMINAL, "Text(label, color = Gray500, fontSize = 9.sp)", "Text(label, color = Gray500, fontSize = style.labelSize.sp)"),
            (TERMINAL, "private val LIVE_STATUSES",
             "private class SummaryStyle(val labelSize: Int)\n\nprivate val DefaultSummary = SummaryStyle(9)\n\nprivate val LIVE_STATUSES"),
        ],
        NEW_OBJECT, "terminal_events", "SummaryLine", (TERMINAL, "    Column(modifier = Modifier.padding(vertical = 3.dp)) {\n"),
    ),
    Case(
        "s07", "devcore", "Count words in every event while composing the summary",
        [(TERMINAL, "    val iterations = events.count { it.eventType == \"agent_iteration\" }\n",
          "    val iterations = events.count { it.eventType == \"agent_iteration\" } + 0 * busyWork()\n"),
         (TERMINAL, "private val LIVE_STATUSES",
          "private fun busyWork(): Int = (1..200_000).sumOf { it.toString().length } % 7\n\nprivate val LIVE_STATUSES")],
        SLOW_WORK, "terminal_events", "SummaryCards", (TERMINAL, "private fun busyWork(): Int = "),
    ),
    Case(
        "s08", "devcore", "Sort the task examples again on every keystroke",
        [(NEW_TASK, "            TASK_EXAMPLES.forEach { example ->",
          "            sortedExamples().forEach { example ->"),
         (NEW_TASK, "/** Mirrors apps/dashboard/src/pages/NewTask.tsx. */",
          "private fun sortedExamples(): List<String> = TASK_EXAMPLES.sortedBy { text -> (1..50_000).sumOf { it.toString().length } + text.length }\n\n"
          "/** Mirrors apps/dashboard/src/pages/NewTask.tsx. */")],
        NO_REMEMBER, "new_task_typing", "NewTaskScreen", (NEW_TASK, "private fun sortedExamples(): List<String> = "),
    ),
    Case(
        "s09", "meetspot", "Give both location fields a new hint object",
        [
            (FIND, "                locating = uiState.locatingField == LocationField.PERSON_A,\n",
             "                locating = uiState.locatingField == LocationField.PERSON_A,\n                hint = FieldHint(\"e.g. UCL, London\"),\n"),
            (FIND, "                locating = uiState.locatingField == LocationField.PERSON_B,\n",
             "                locating = uiState.locatingField == LocationField.PERSON_B,\n                hint = FieldHint(\"e.g. Camden\"),\n"),
            (FIND, "    locating: Boolean,\n", "    locating: Boolean,\n    hint: FieldHint,\n"),
            (FIND, 'placeholder = { Text("e.g. UCL, London") },', "placeholder = { Text(hint.text) },"),
            (FIND, "@Composable\nprivate fun LocationField(", "private class FieldHint(val text: String)\n\n@Composable\nprivate fun LocationField("),
        ],
        NEW_OBJECT, "find_minutes", "LocationField", (FIND, "    Column(modifier = modifier.padding(bottom = 12.dp)) {\n"),
    ),
    Case(
        "s10", "meetspot", "Pass the whole screen state to the travel mode menu",
        [
            (FIND, "TravelModeDropdown(uiState.travelMode, viewModel::onTravelModeChange)",
             "TravelModeDropdown(uiState, viewModel::onTravelModeChange)"),
            (FIND, "private fun TravelModeDropdown(selected: String, onSelect: (String) -> Unit) {\n",
             "private fun TravelModeDropdown(state: FindUiState, onSelect: (String) -> Unit) {\n    val selected = state.travelMode\n"),
        ],
        STATE_HIGH, "find_typing", "TravelModeDropdown", (FIND, "    var expanded by remember { mutableStateOf(false) }\n"),
    ),
    Case(
        "s11", "meetspot", "Tidy the names into a new list before showing the place cards",
        [(RESULTS, "PlaceCard(index + 1, place, participantNames, modifier", "PlaceCard(index + 1, place, participantNames.map { it.trim() }, modifier")],
        NEW_OBJECT, "results_update", "PlaceCard", (RESULTS, "    val uriHandler = LocalUriHandler.current\n"),
    ),
    Case(
        "s12", "meetspot", "Rebuild the meeting time on every composition",
        [(FIND, "DateTimeField(value = uiState.meetingTime,",
          "DateTimeField(value = java.time.ZonedDateTime.of(uiState.meetingTime.toLocalDateTime(), uiState.meetingTime.zone),")],
        NEW_OBJECT, "find_typing", "DateTimeField", (DATE, "    var showDatePicker by remember { mutableStateOf(false) }\n"),
    ),
    Case(
        "s13", "meetspot", "Score every place while composing the results",
        [(RESULTS, "    val ordered = data.aiDecision?.let {", "    scorePlaces()\n    val ordered = data.aiDecision?.let {"),
         (RESULTS, "@Composable\nprivate fun PlaceCard(",
          "private fun scorePlaces(): Int = (1..200_000).sumOf { it.toString().length }\n\n@Composable\nprivate fun PlaceCard(")],
        SLOW_WORK, "results_update", "ResultsPanel", (RESULTS, "private fun scorePlaces(): Int = "),
    ),
    Case(
        "s14", "meetspot", "Work out whether the form is ready at the top of the screen",
        [
            (FIND, "    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp)) {\n",
             "    val ready = uiState.personA.isNotBlank() && uiState.personB.isNotBlank() && uiState.query.isNotBlank()\n\n"
             "    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp)) {\n"),
            (FIND, "enabled = !uiState.submitting && uiState.personA.isNotBlank() && uiState.personB.isNotBlank() && uiState.query.isNotBlank(),",
             "enabled = !uiState.submitting && ready,"),
        ],
        STATE_HIGH, "find_typing", "FindScreen", (FIND, "    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp)) {\n"),
    ),
    Case(
        "s15", "jetchat", "Read the scroll position directly instead of through derivedStateOf",
        [(CONVERSATION,
          "        val jumpToBottomButtonEnabled by remember {\n            derivedStateOf {\n"
          "                scrollState.firstVisibleItemIndex != 0 ||\n"
          "                    scrollState.firstVisibleItemScrollOffset > jumpThreshold\n            }\n        }\n",
          "        val jumpToBottomButtonEnabled = scrollState.firstVisibleItemIndex != 0 ||\n"
          "            scrollState.firstVisibleItemScrollOffset > jumpThreshold\n")],
        SCROLL, "conversation_scroll", "Messages", (CONVERSATION, "    Box(modifier = modifier) {\n\n"),
    ),
    Case(
        "s16", "jetchat", "Raise the input panel when there is a draft, read at the top",
        [
            (INPUT, "    // Used to decide if the keyboard should be shown\n",
             "    val elevation = if (textState.text.isEmpty()) 2.dp else 3.dp\n\n    // Used to decide if the keyboard should be shown\n"),
            (INPUT, "    Surface(tonalElevation = 2.dp, contentColor", "    Surface(tonalElevation = elevation, contentColor"),
        ],
        STATE_HIGH, "conversation_typing", "UserInput", (INPUT, "    // Used to decide if the keyboard should be shown\n"),
    ),
    Case(
        "s17", "jetchat", "Show the draft's length in the title bar",
        [
            (CONVERSATION, "    val scrollState = rememberLazyListState()\n",
             "    val scrollState = rememberLazyListState()\n    var draft by remember { mutableStateOf(\"\") }\n"),
            (CONVERSATION, "channelName = uiState.channelName,\n", "channelName = uiState.channelName + \" (${draft.length})\",\n"),
            (CONVERSATION, "            UserInput(\n", "            UserInput(\n                onDraftChange = { draft = it },\n"),
            (INPUT, "fun UserInput(onMessageSent: (String) -> Unit,", "fun UserInput(onMessageSent: (String) -> Unit, onDraftChange: (String) -> Unit = {},"),
            (INPUT, "onTextChanged = { textState = it },", "onTextChanged = { textState = it; onDraftChange(it.text) },"),
        ],
        STATE_HIGH, "conversation_typing", "ConversationContent",
        (CONVERSATION, "    var functionalityNotAvailablePopupShown by remember { mutableStateOf(false) }\n"),
    ),
    Case(
        "s18", "jetchat", "Give the selector row a new style object",
        [
            (INPUT, "                currentInputSelector = currentInputSelector,\n",
             "                currentInputSelector = currentInputSelector,\n                style = SelectorStyle(72),\n"),
            (INPUT, "    currentInputSelector: InputSelector,\n", "    currentInputSelector: InputSelector,\n    style: SelectorStyle,\n"),
            (INPUT, "            .height(72.dp)\n", "            .height(style.height.dp)\n"),
            (INPUT, "enum class EmojiStickerSelector {", "private class SelectorStyle(val height: Int)\n\nenum class EmojiStickerSelector {"),
        ],
        NEW_OBJECT, "conversation_typing", "UserInputSelector",
        (INPUT, "        val disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)\n"),
    ),
    Case(
        "s19", "jetchat", "Do slow work each time a message is formatted",
        [(FORMATTER, "    val tokens = symbolPattern.findAll(text)\n",
          "    checkSpelling()\n    val tokens = symbolPattern.findAll(text)\n"),
         (FORMATTER, "// Regex containing the syntax tokens\n",
          "private fun checkSpelling(): Int = (1..200_000).sumOf { it.toString().length }\n\n// Regex containing the syntax tokens\n")],
        SLOW_WORK, "conversation_send", "messageFormatter", (FORMATTER, "private fun checkSpelling(): Int = "),
    ),
    Case(
        "s20", "jetchat", "Key the record button by the draft, so it is rebuilt on every keystroke",
        [
            (INPUT, "        RecordButton(\n", "        androidx.compose.runtime.key(textFieldValue.text) { RecordButton(\n"),
            (INPUT, "            modifier = Modifier.fillMaxHeight(),\n        )\n    }\n}\n\n@Composable\nprivate fun BoxScope.UserInputTextField(",
             "            modifier = Modifier.fillMaxHeight(),\n        ) }\n    }\n}\n\n@Composable\nprivate fun BoxScope.UserInputTextField("),
        ],
        LOST, "conversation_typing", "RecordButton", (JETCHAT + "conversation/RecordButton.kt", "    val transition = updateTransition("),
    ),
]

REPO_LABEL_OLD = """                    Text(
                        text = run.repo,
                        color = Gray400,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .background(Gray700, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
"""

EXAMPLES_OLD = """            TASK_EXAMPLES.forEach { example ->
                TextButton(
                    onClick = { viewModel.onDescriptionChange(example) },
                    enabled = !uiState.submitting,
                ) {
                    Text("+ $example", color = Gray400, fontSize = 12.sp)
                }
            }
"""

SUMMARY_LINE = """@Composable
private fun SummaryLine(label: String, value: String, color: Color) {
    Column(modifier = Modifier.padding(vertical = 3.dp)) {
        Text(label, color = Gray500, fontSize = 9.sp)
        Text(value, color = color, fontSize = 12.sp)
    }
}
"""

JOURNEYS_OLD = """            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 10.dp)) {
                place.journeys.forEachIndexed { journeyIndex, journey ->
                    val name = participantNames.getOrNull(journeyIndex) ?: "Person ${journeyIndex + 1}"
                    Text(
                        "$name  ${journey.minutes} min · ${journey.distanceKm} km",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 12.sp,
                    )
                }
            }
"""

FIND_HEADING_OLD = """            Text("NO MORE “WHERE SHOULD WE MEET?”", color = Green, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            Text("A place that works for both of you", fontWeight = FontWeight.ExtraBold, fontSize = 24.sp, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp))
"""

AVATAR_OLD = """            Image(
                modifier = Modifier
                    .clickable(onClick = { onAuthorClick(msg.author) })
                    .padding(horizontal = 16.dp)
                    .size(42.dp)
                    .border(1.5.dp, borderColor, CircleShape)
                    .border(3.dp, MaterialTheme.colorScheme.surface, CircleShape)
                    .clip(CircleShape)
                    .align(Alignment.Top),
                painter = painterResource(id = msg.authorImage),
                contentScale = ContentScale.Crop,
                contentDescription = null,
            )
"""

DAY_HEADER_LINE = """@Composable
private fun RowScope.DayHeaderLine() {
    HorizontalDivider(
        modifier = Modifier
            .weight(1f)
            .align(Alignment.CenterVertically),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
    )
}
"""

HARMLESS = [
    Case("h01", "devcore", "Reword the runs heading",
         [(RUNS, "All task runs and their current status.", "Every task run and its current status.")]),
    Case("h02", "devcore", "Rename StageBadge to StagePill",
         [(BADGE, "fun StageBadge(", "fun StagePill("), (TERMINAL, "StageBadge(stage = event.stage)", "StagePill(stage = event.stage)")]),
    Case("h03", "devcore", "Rename the log row's parameter",
         [(TERMINAL, LOG_ROW, "private fun LogRow(entry: RunEvent) {\n    val event = entry")]),
    Case("h04", "devcore", "Extract the repository label from the run card",
         [(RUN_CARD, REPO_LABEL_OLD, "                    RepoLabel(run.repo)\n"),
          (RUN_CARD, "/** Mirrors apps/dashboard/src/components/RunCard.tsx. */", """@Composable
private fun RepoLabel(repo: String) {
    Text(
        text = repo,
        color = Gray400,
        fontSize = 11.sp,
        modifier = Modifier
            .background(Gray700, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** Mirrors apps/dashboard/src/components/RunCard.tsx. */""")]),
    Case("h05", "devcore", "Move SummaryLine to its own file",
         [(TERMINAL, SUMMARY_LINE, "")],
         new_files={DEVCORE + "components/SummaryLine.kt": """package com.devclaw.dashboard.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devclaw.dashboard.ui.theme.Gray500

""" + SUMMARY_LINE.replace("private fun", "internal fun")}),
    Case("h06", "devcore", "Extract the task examples into their own composable",
         [(NEW_TASK, EXAMPLES_OLD, "            TaskExamples(enabled = !uiState.submitting, onPick = viewModel::onDescriptionChange)\n"),
          (NEW_TASK, "/** Mirrors apps/dashboard/src/pages/NewTask.tsx. */", """@Composable
private fun TaskExamples(enabled: Boolean, onPick: (String) -> Unit) {
    TASK_EXAMPLES.forEach { example ->
        TextButton(onClick = { onPick(example) }, enabled = enabled) {
            Text("+ $example", color = Gray400, fontSize = 12.sp)
        }
    }
}

/** Mirrors apps/dashboard/src/pages/NewTask.tsx. */""")]),
    Case("h07", "devcore", "Reword a heading on the plan card",
         [(PLAN, '"RISK FLAGS"', '"THINGS TO WATCH"')]),
    Case("h08", "devcore", "Add a long comment above the terminal, which moves every line",
         [(TERMINAL, "private val LIVE_STATUSES", "// Statuses\n// that\n// mean\n// work\n// is\n// still\n// going\n// on.\nprivate val LIVE_STATUSES")]),
    Case("h09", "meetspot", "Reword the label above the results",
         [(RESULTS, '"BEST COMPROMISES"', '"FAIREST PLACES"')]),
    Case("h10", "meetspot", "Rename the location field composable",
         [(FIND, "            LocationField(\n                label = \"A ·", "            StartingPointField(\n                label = \"A ·"),
          (FIND, "            LocationField(\n                label = \"B ·", "            StartingPointField(\n                label = \"B ·"),
          (FIND, "private fun LocationField(", "private fun StartingPointField(")]),
    Case("h11", "meetspot", "Extract the journey times from the place card",
         [(RESULTS, JOURNEYS_OLD, "            JourneyTimes(place, participantNames)\n"),
          (RESULTS, "@Composable\nprivate fun PlaceCard(", "@Composable\nprivate fun JourneyTimes(place: PlaceRecommendation, participantNames: List<String>) {\n"
           + JOURNEYS_OLD + "}\n\n@Composable\nprivate fun PlaceCard(")]),
    Case("h12", "meetspot", "Extract the heading of the find screen",
         [(FIND, FIND_HEADING_OLD, "            FindHeading()\n"),
          (FIND, "@Composable\nprivate fun LocationField(", "@Composable\nprivate fun FindHeading() {\n    Column {\n" + FIND_HEADING_OLD + "    }\n}\n\n@Composable\nprivate fun LocationField(")]),
    Case("h13", "meetspot", "Rename the place card and its parameter",
         [(RESULTS, "PlaceCard(index + 1, place, participantNames, modifier", "SuggestedPlace(index + 1, place, participantNames, modifier"),
          (RESULTS, "private fun PlaceCard(rank: Int,", "private fun SuggestedPlace(rank: Int,")]),
    Case("h14", "meetspot", "Add a little space inside the place cards",
         [(RESULTS, "Column(modifier = Modifier.padding(18.dp)) {", "Column(modifier = Modifier.padding(20.dp)) {")]),
    Case("h15", "jetchat", "Reword a day divider",
         [(CONVERSATION, 'DayHeader("Today")', 'DayHeader("This morning")')]),
    Case("h16", "jetchat", "Rename ClickableMessage",
         [(CONVERSATION, "            ClickableMessage(\n", "            TappableMessage(\n"),
          (CONVERSATION, "fun ClickableMessage(", "fun TappableMessage(")]),
    Case("h17", "jetchat", "Extract the avatar from the message",
         [(CONVERSATION, AVATAR_OLD, "            AuthorAvatar(msg, borderColor, onAuthorClick)\n"),
          (CONVERSATION, "@Composable\nfun AuthorAndTextMessage(", "@Composable\nprivate fun RowScope.AuthorAvatar(msg: Message, borderColor: Color, onAuthorClick: (String) -> Unit) {\n"
           + AVATAR_OLD + "}\n\n@Composable\nfun AuthorAndTextMessage(")]),
    Case("h18", "jetchat", "Move the day divider's line to its own file",
         [(CONVERSATION, DAY_HEADER_LINE, "")],
         new_files={JETCHAT + "conversation/DayHeaderLine.kt": """package com.example.compose.jetchat.conversation

import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

""" + DAY_HEADER_LINE.replace("private fun", "internal fun")}),
    Case("h19", "jetchat", "Put the send button's label in a box",
         [(INPUT, "            Text(\n                stringResource(id = R.string.send),\n                modifier = Modifier.padding(horizontal = 16.dp),\n            )\n",
           "            Box {\n                Text(\n                    stringResource(id = R.string.send),\n                    modifier = Modifier.padding(horizontal = 16.dp),\n                )\n            }\n")]),
    Case("h20", "jetchat", "Put the message text in a local variable",
         [(CONVERSATION, "    val uriHandler = LocalUriHandler.current\n", "    val uriHandler = LocalUriHandler.current\n    val content = message.content\n"),
          (CONVERSATION, "        text = message.content,\n", "        text = content,\n")]),
]

CASES = PRACTICE + SLOWDOWNS + HARMLESS
