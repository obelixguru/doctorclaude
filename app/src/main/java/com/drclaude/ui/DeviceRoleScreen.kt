package com.drclaude.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChildCare
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drclaude.ui.theme.AccentGreen
import com.drclaude.ui.theme.BorderLight
import com.drclaude.ui.theme.CardWhite
import com.drclaude.ui.theme.GlucoseStatus
import com.drclaude.ui.theme.InkDim
import com.drclaude.ui.theme.InkMuted
import com.drclaude.ui.theme.InkPrimary
import com.drclaude.ui.theme.LightBg

/** One followed person, for the "whose phone is this?" picker. */
data class RolePatient(val patientId: String, val label: String)

/**
 * One-time "whose phone is this?" question, asked once the account is connected.
 *
 * One LibreLinkUp account can follow several people, and the Profile tab lets you switch between
 * them. On a phone that belongs to one followed person, an entry could land on someone else's
 * record, so the person is asked for. Answering here pins the device to the person it was set up for.
 *
 * Choosing the child option asks WHICH person explicitly, because the active patient on a phone
 * freshly logged in is simply the account's first one.
 *
 * The pin is FINAL, by design: a device locked to a person cannot be
 * unlocked, only reinstalled. So it takes an explicit confirmation naming that person.
 */
@Composable
fun DeviceRoleScreen(
    lang: Lang,
    patients: List<RolePatient>,
    onPickParent: () -> Unit,
    onPickChild: (RolePatient) -> Unit,
) {
    val s = roleStringsFor(lang)
    var choosingPerson by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf<RolePatient?>(null) }

    Surface(color = LightBg, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Spacer(Modifier.height(24.dp))
            Text(
                if (choosingPerson) s.pickPersonTitle else s.title,
                color = InkPrimary, fontSize = 26.sp, fontWeight = FontWeight.Black, lineHeight = 30.sp
            )
            Text(
                if (choosingPerson) s.pickPersonBody else s.intro,
                color = InkMuted, fontSize = 14.sp, lineHeight = 20.sp
            )

            if (!choosingPerson) {
                RoleCard(
                    icon = Icons.Outlined.Shield,
                    title = s.parentTitle,
                    body = s.parentBody,
                    onClick = onPickParent
                )
                RoleCard(
                    icon = Icons.Outlined.ChildCare,
                    title = s.childTitle,
                    body = s.childBody,
                    // Never pins straight away: which person comes next, then a confirmation.
                    onClick = { choosingPerson = true }
                )
                Text(s.changeLater, color = InkDim, fontSize = 12.sp, lineHeight = 17.sp)
            } else {
                patients.forEach { p ->
                    RoleCard(
                        icon = Icons.Outlined.ChildCare,
                        title = p.label,
                        body = String.format(s.childBodyNamed, p.label),
                        onClick = { confirming = p }
                    )
                }
                if (patients.isEmpty()) {
                    Text(s.patientsUnavailable, color = GlucoseStatus.WARNING.strong, fontSize = 13.sp, lineHeight = 18.sp)
                }
                Text(
                    s.confirmNo,
                    color = AccentGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { choosingPerson = false }.padding(top = 4.dp)
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    confirming?.let { p ->
        AlertDialog(
            onDismissRequest = { confirming = null },
            title = { Text(String.format(s.confirmTitle, p.label), color = InkPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = { Text(String.format(s.confirmBody, p.label), color = InkMuted, fontSize = 13.sp, lineHeight = 18.sp) },
            confirmButton = {
                TextButton(onClick = { confirming = null; onPickChild(p) }) {
                    Text(s.confirmYes, color = GlucoseStatus.DANGER.strong2, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirming = null }) { Text(s.confirmNo, color = InkMuted) }
            },
            containerColor = CardWhite,
        )
    }
}

@Composable
private fun RoleCard(icon: ImageVector, title: String, body: String, onClick: () -> Unit) {
    Surface(
        color = CardWhite,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, BorderLight),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
    ) {
        Row(
            Modifier.padding(16.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(44.dp).background(AccentGreen.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = AccentGreen, modifier = Modifier.size(22.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.weight(1f)) {
                Text(title, color = InkPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(body, color = InkMuted, fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
    }
}

/**
 * Small badge shown in Profile so the current role is always visible, never a hidden mode.
 *
 * The role alone answers "whose PHONE is this?", and that was being read as an answer to "whose DATA
 * am I looking at?" — a parent phone showed "Mon téléphone (parent)" directly above the followed
 * person's glucose and profile form. [recordLabel] answers the second question explicitly, and
 * says so plainly when the person can't be identified (a connections list the app failed to read
 * leaves the app showing a record it cannot name).
 */
@Composable
fun DeviceRoleBadge(
    lang: Lang,
    isChild: Boolean,
    patientLabel: String?,
    recordLabel: String?,
    onChange: () -> Unit
) {
    val s = roleStringsFor(lang)
    Surface(
        color = CardWhite,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, BorderLight),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                s.badgeTitle,
                color = InkPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    if (isChild) Icons.Outlined.ChildCare else Icons.Outlined.Shield,
                    contentDescription = null, tint = AccentGreen, modifier = Modifier.size(18.dp)
                )
                Text(
                    if (isChild) (patientLabel?.takeIf { it.isNotBlank() }
                        ?.let { String.format(s.badgeChildNamed, it) } ?: s.badgeChild)
                    else s.badgeParent,
                    color = InkPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium
                )
            }
            Text(
                if (!recordLabel.isNullOrBlank()) String.format(s.badgeRecord, recordLabel)
                else s.badgeRecordUnknown,
                color = if (recordLabel.isNullOrBlank()) GlucoseStatus.WARNING.strong else InkPrimary,
                fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp
            )
            Text(
                if (isChild) s.badgeChildNote else s.badgeParentNote,
                color = InkMuted, fontSize = 11.sp, lineHeight = 15.sp
            )
            // A pinned device offers NO way back — that is the point of the lock.
            // Only a reinstall (which wipes the encrypted prefs) clears it.
            if (isChild) {
                Text(s.lockedForGood, color = InkDim, fontSize = 11.sp, lineHeight = 15.sp)
            } else {
                Text(
                    s.change,
                    color = AccentGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable(onClick = onChange).padding(top = 2.dp)
                )
            }
        }
    }
}
