package com.drclaude.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drclaude.BuildConfig
import com.drclaude.data.AppUpdater
import com.drclaude.data.AppUpdater.State
import com.drclaude.data.UpdateInfo
import com.drclaude.ui.theme.CardWhite
import com.drclaude.ui.theme.FlatBlue
import com.drclaude.ui.theme.GlucoseStatus
import com.drclaude.ui.theme.InkDim
import com.drclaude.ui.theme.InkMuted
import com.drclaude.ui.theme.InkPrimary
import kotlinx.coroutines.launch

private val UpdateBlue = FlatBlue
private val UpdateWash = Color(0xFFEFF6FF)
private val UpdateRed = GlucoseStatus.DANGER.strong2

/** GLOBAL "new version" banner, on every tab, under the safety banners (network, service, audio):
 *  the update is never more important than the glucose. One button does everything. */
@Composable
fun UpdateBanner(lang: Lang) {
    val st by AppUpdater.state.collectAsState()
    val context = LocalContext.current
    val us = updateStringsFor(lang)
    AnimatedVisibility(
        visible = st !is State.None,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
    ) {
        val s = st
        val failed = s is State.Failed
        Surface(
            color = UpdateWash,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, if (failed) UpdateRed else UpdateBlue),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.SystemUpdate, contentDescription = null, tint = UpdateBlue, modifier = Modifier.size(20.dp))
                    Column(Modifier.weight(1f)) {
                        when (s) {
                            is State.Available -> {
                                Text(us.availableFmt.format(s.info.versionName), color = InkPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                val notes = if (lang == Lang.ES) s.info.notesEs.ifBlank { s.info.notesFr } else s.info.notesFr
                                if (notes.isNotBlank()) Text(notes, color = InkMuted, fontSize = 12.sp, lineHeight = 16.sp)
                            }
                            is State.Downloading ->
                                Text(us.downloadingFmt.format(s.info.versionName, s.pct), color = InkPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            is State.NeedsPermission ->
                                Text(us.permission, color = InkPrimary, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
                            is State.Installing ->
                                Text(us.installingFmt.format(s.info.versionName), color = InkPrimary, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
                            is State.Failed -> Text(
                                when (s.why) {
                                    AppUpdater.Failure.NETWORK -> us.failNetwork
                                    AppUpdater.Failure.CORRUPT -> us.failCorrupt
                                    AppUpdater.Failure.OTHER_KEY -> us.failOtherKey
                                    AppUpdater.Failure.STORAGE -> us.failStorage
                                    AppUpdater.Failure.INSTALL -> us.failInstall + (s.detail?.let { " ($it)" } ?: "")
                                },
                                color = UpdateRed, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium,
                            )
                            State.None -> Unit
                        }
                    }
                    when (s) {
                        is State.Available -> UpdateButton(us.updateBtn) { AppUpdater.start(context) }
                        is State.NeedsPermission -> UpdateButton(us.permissionBtn) {
                            runCatching { context.startActivity(AppUpdater.permissionIntent(context)) }
                        }
                        is State.Failed -> if (s.why != AppUpdater.Failure.OTHER_KEY) UpdateButton(us.retryBtn) { AppUpdater.start(context) }
                        is State.Installing -> TextButton(onClick = { AppUpdater.start(context) }) {
                            Text(us.relaunchBtn, color = UpdateBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        else -> Unit
                    }
                }
                if (s is State.Downloading) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { s.pct / 100f },
                        color = UpdateBlue,
                        trackColor = UpdateBlue.copy(alpha = 0.15f),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun UpdateButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = UpdateBlue, contentColor = Color.White),
        shape = RoundedCornerShape(50),
    ) { Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
}

/** Bottom of Profile: which build runs, and a button to ask the server right now. */
@Composable
fun UpdateVersionRow(lang: Lang) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val us = updateStringsFor(lang)
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<AppUpdater.CheckResult?>(null) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "Dr Claude ${BuildConfig.VERSION_NAME} · ${BuildConfig.APPLICATION_ID}",
            color = InkDim, fontSize = 10.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
        )
        TextButton(
            enabled = !checking,
            onClick = {
                checking = true
                scope.launch {
                    result = try { AppUpdater.check(context, 0L) } finally { checking = false }
                }
            },
        ) {
            Text(if (checking) us.checking else us.checkBtn, color = UpdateBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        val line = when (result) {
            AppUpdater.CheckResult.UP_TO_DATE -> us.upToDate
            AppUpdater.CheckResult.AVAILABLE -> us.foundAbove
            AppUpdater.CheckResult.ERROR -> us.checkError
            else -> null
        }
        if (line != null && !checking) Text(line, color = InkMuted, fontSize = 11.sp, textAlign = TextAlign.Center)
        WayBack(lang, us)
    }
}

/** "Back to 5.0", only while the server keeps the previous version for this build. */
@Composable
private fun WayBack(lang: Lang, us: UpdateStrings) {
    val context = LocalContext.current
    var info by remember { mutableStateOf<UpdateInfo?>(null) }
    var asking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { info = AppUpdater.wayBack() }
    val previous = info ?: return
    val label = us.backFmt.format(previous.versionName)
    TextButton(onClick = { asking = true }) {
        Text("↩ $label", color = InkMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text("$label ?", color = InkPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold) },
        text = { Text(us.backSub, color = InkMuted, fontSize = 14.sp) },
        confirmButton = {
            TextButton(onClick = { asking = false; AppUpdater.goBack(context, previous) }) {
                Text(us.backYes, color = UpdateBlue, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(stringsFor(lang).cancel, color = InkMuted) } },
        containerColor = CardWhite,
    )
}
