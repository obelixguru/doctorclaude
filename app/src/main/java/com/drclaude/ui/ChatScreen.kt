package com.drclaude.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drclaude.ai.ChatLine
import com.drclaude.ai.ChatProblem
import com.drclaude.ai.ChatState
import com.drclaude.ui.theme.*

// ANY QUESTION, like a normal assistant: the talk, one field, one button. Easy or hard is decided by the server;
// "think more" is there for the one time it was wrong.

private val Mine = Color(0xFFEAF1FE)

/** On the home, under the challenge: it looks like the field it opens. */
@Composable
fun ChatEntry(lang: Lang, onClick: () -> Unit) {
    Surface(
        color = CardWhite, shape = RoundedCornerShape(50), border = BorderStroke(1.dp, BorderLight),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onClick),
    ) {
        Row(
            Modifier.heightIn(min = 46.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Lucide.Chat, null, tint = InkMuted, modifier = Modifier.size(18.dp))
            Text(chatStringsFor(lang).entry, color = InkMuted, fontSize = 14.sp)
        }
    }
}

@Composable
fun ChatScreen(
    state: ChatState, lang: Lang,
    onAsk: (String) -> Unit, onAgain: (think: Boolean) -> Unit, onClear: () -> Unit, onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = chatStringsFor(lang)
    var draft by rememberSaveable { mutableStateOf("") }
    var clearing by remember { mutableStateOf(false) }
    var emergency by remember { mutableStateOf(false) }
    val waiting = state.waitingSinceMs != null
    val list = rememberLazyListState()
    val focus = LocalFocusManager.current
    // The last line is the one to read: the question just asked, then the top of its answer.
    LaunchedEffect(state.lines.size, waiting) {
        if (state.lines.isNotEmpty()) list.animateScrollToItem((state.lines.size - if (waiting) 1 else 2).coerceAtLeast(0))
    }
    fun send(text: String) { if (text.isNotBlank() && !waiting) { onAsk(text); draft = ""; focus.clearFocus() } }

    Column(modifier.fillMaxSize().background(LightBg).imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackButton(onBack)
            Text(cs.title, color = InkPrimary, fontSize = 18.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
            if (state.lines.isNotEmpty()) IconButton(onClick = { clearing = true }) {
                Icon(Lucide.NewChat, cs.newTalk, tint = InkMuted, modifier = Modifier.size(20.dp))
            }
        }
        if (state.lines.isEmpty()) Ideas(cs, Modifier.weight(1f)) { send(it) }
        else LazyColumn(
            state = list, modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(state.lines.size) { i ->
                val line = state.lines[i]
                if (line.mine) Asked(line.text)
                else Answered(
                    line, cs, canThinkMore = i == state.lines.lastIndex && !waiting && !line.deep && !line.urgent,
                    onThinkMore = { onAgain(true) }, onEmergency = { emergency = true },
                )
            }
            if (waiting) item { Waiting(state, cs) }
            if (state.problem != null) item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val full = state.problem == ChatProblem.DAY_FULL
                    Text(if (full) cs.dayFull else cs.noAnswer, color = InkMuted, fontSize = 14.sp)
                    if (!full) Chip(cs.retry, Lucide.Again) { onAgain(false) }
                }
            }
        }
        Field(draft, { draft = it }, cs.hint, enabled = !waiting) { send(draft) }
        Text(
            cs.note, color = InkDim, fontSize = 10.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        )
    }
    if (emergency) EmergencyDialog(lang) { emergency = false }
    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false },
        title = { Text(cs.newTalk, color = InkPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        confirmButton = { TextButton(onClick = { clearing = false; onClear() }) { Text(cs.newTalkYes, color = AccentGreen, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text(LocalStrings.current.cancel, color = InkMuted) } },
        containerColor = CardWhite,
    )
}

@Composable
private fun Ideas(cs: ChatStrings, modifier: Modifier, onPick: (String) -> Unit) {
    Column(
        modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Lucide.Chat, null, tint = InkDim, modifier = Modifier.size(34.dp))
        Text(cs.emptyTitle, color = InkPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
        for (idea in cs.ideas) Surface(
            color = CardWhite, shape = RoundedCornerShape(50), border = BorderStroke(1.dp, BorderLight),
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable(role = Role.Button) { onPick(idea) },
        ) { Text(idea, color = InkMuted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)) }
    }
}

@Composable
private fun Asked(text: String) {
    Row(Modifier.fillMaxWidth().padding(start = 40.dp), horizontalArrangement = Arrangement.End) {
        SelectionContainer(Modifier.clip(RoundedCornerShape(18.dp)).background(Mine).padding(horizontal = 14.dp, vertical = 9.dp)) {
            Text(text, color = InkPrimary, fontSize = 15.sp, lineHeight = 21.sp)
        }
    }
}

@Composable
private fun Answered(line: ChatLine, cs: ChatStrings, canThinkMore: Boolean, onThinkMore: () -> Unit, onEmergency: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (line.urgent) Button(
            onClick = onEmergency, shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = FlatRed, contentColor = Color.White),
        ) {
            Icon(Lucide.Phone, null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(cs.emergency, fontWeight = FontWeight.Bold)
        }
        SelectionContainer {
            Text(remember(line.text) { richText(line.text) }, color = InkPrimary, fontSize = 15.sp, lineHeight = 22.sp)
        }
        if (line.deep) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(Lucide.Brain, null, tint = InkDim, modifier = Modifier.size(13.dp))
            Text(cs.deepBadge, color = InkDim, fontSize = 11.sp)
        }
        if (canThinkMore) Chip(cs.thinkMore, Lucide.Brain, onThinkMore)
    }
}

@Composable
private fun Waiting(state: ChatState, cs: ChatStrings) {
    // Past the time of a quick answer, the question has gone to the one that thinks.
    val now = rememberNow(1_000L)
    val deep = state.deep || now - (state.waitingSinceMs ?: now) > 14_000L
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(Modifier.size(15.dp), color = InkDim, strokeWidth = 2.dp)
        Text(if (deep) cs.thinkingDeep else cs.thinking, color = InkMuted, fontSize = 14.sp)
    }
}

@Composable
private fun Chip(text: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(TrackGrey).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, tint = InkMuted, modifier = Modifier.size(14.dp))
        Text(text, color = InkMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, hint: String, enabled: Boolean, onSend: () -> Unit) {
    val ready = enabled && value.isNotBlank()
    Surface(
        color = CardWhite, shape = RoundedCornerShape(24.dp), border = BorderStroke(1.dp, BorderLight),
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.Bottom) {
            BasicTextField(
                value, { onChange(it.take(4000)) },
                textStyle = TextStyle(color = InkPrimary, fontSize = 16.sp, lineHeight = 22.sp),
                cursorBrush = SolidColor(AccentGreen),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                maxLines = 6,
                modifier = Modifier.weight(1f).padding(vertical = 9.dp),
                decorationBox = { field ->
                    if (value.isEmpty()) Text(hint, color = InkDim, fontSize = 16.sp)
                    field()
                },
            )
            Box(
                Modifier.padding(start = 6.dp).size(40.dp).clip(CircleShape).background(if (ready) AccentGreen else TrackGrey)
                    .clickable(enabled = ready, role = Role.Button, onClick = onSend),
                contentAlignment = Alignment.Center,
            ) { Icon(Lucide.ArrowUp, hint, tint = if (ready) Color.White else InkDim, modifier = Modifier.size(20.dp)) }
        }
    }
}

/** The arrow of the pages that cover the tabs. */
@Composable
internal fun BackButton(onBack: () -> Unit) = IconButton(onClick = onBack) {
    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = InkPrimary)
}
