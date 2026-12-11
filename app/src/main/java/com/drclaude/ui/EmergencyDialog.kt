package com.drclaude.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.TelephonyManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.drclaude.MechabeticsApp
import com.drclaude.data.EmergencyNumbers
import com.drclaude.data.Relative
import com.drclaude.data.Relatives
import com.drclaude.ui.theme.*

// WHO TO CALL, one tap from the number. At the very bottom of the settings, and under an answer of the assistant that
// recognised an emergency.
//
// One tap calls, except for the numbers Android itself treats as emergency numbers (112 and its like): no app may dial
// those, so the phone's keypad opens with the number typed, and the green button does the rest.

/** At the bottom of the settings: one quiet line. */
@Composable
fun EmergencyRow(lang: Lang) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { open = true }.padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Lucide.Phone, null, tint = InkMuted, modifier = Modifier.size(15.dp))
        Text(emergencyStringsFor(lang).row, color = InkMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    }
    if (open) EmergencyDialog(lang) { open = false }
}

@Composable
fun EmergencyDialog(lang: Lang, onClose: () -> Unit) {
    val context = LocalContext.current
    val store = remember { (context.applicationContext as MechabeticsApp).store }
    val es = emergencyStringsFor(lang)
    val lines = remember { EmergencyNumbers.of(countryOf(context, lang)) }
    var relatives by remember { mutableStateOf(Relatives.decode(store.relatives)) }
    var adding by remember { mutableStateOf(false) }
    fun save(list: List<Relative>) { relatives = list; store.relatives = Relatives.encode(list) }

    var wanted by remember { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        wanted?.let { dial(context, it, direct = granted) }
        wanted = null
    }
    fun mayCall() = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
    fun call(number: String) {
        when {
            isEmergency(context, number) -> dial(context, number, direct = false)
            mayCall() -> dial(context, number, direct = true)
            else -> { wanted = number; permission.launch(Manifest.permission.CALL_PHONE) }
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = CardWhite, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth().padding(20.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(es.title, color = InkPrimary, fontSize = 18.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
                    IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                        Icon(Lucide.Close, es.close, tint = InkMuted, modifier = Modifier.size(18.dp))
                    }
                }
                Surface(
                    color = FlatRed, shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) { call("112") },
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Lucide.Phone, null, tint = Color.White, modifier = Modifier.size(22.dp))
                        Column {
                            Text("112", color = Color.White, fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Black)
                            Text("${es.all} · ${es.greenButton}", color = Color.White, fontSize = 12.sp, lineHeight = 16.sp)
                        }
                    }
                }
                for (r in relatives) Line(r.name, r.number, onRemove = { save(relatives - r) }) { call(r.number) }
                if (adding) AddRelative(es) { r ->
                    adding = false
                    if (r != null) {
                        save(relatives + r)
                        // Asked now, at a calm moment, rather than on the day a call cannot wait.
                        if (!mayCall()) permission.launch(Manifest.permission.CALL_PHONE)
                    }
                }
                else if (relatives.size < Relatives.MAX) Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { adding = true }.padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    Icon(Lucide.Plus, null, tint = AccentGreen, modifier = Modifier.size(16.dp))
                    Text(es.addRelative, color = AccentGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                for (l in lines) Line(if (lang == Lang.ES) l.es else l.fr, l.shown) { call(l.number) }
            }
        }
    }
}

@Composable
private fun Line(name: String, number: String, onRemove: (() -> Unit)? = null, onCall: () -> Unit) {
    Surface(
        color = CardWhite, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, BorderLight),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onCall),
    ) {
        Row(Modifier.heightIn(min = 48.dp).padding(start = 12.dp, end = if (onRemove != null) 2.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Lucide.Phone, null, tint = InkMuted, modifier = Modifier.size(16.dp))
            Text(name, color = InkPrimary, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 8.dp))
            Text(number, color = InkPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            if (onRemove != null) IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
                Icon(Lucide.Close, null, tint = InkDim, modifier = Modifier.size(14.dp))
            }
        }
    }
}

@Composable
private fun AddRelative(es: EmergencyStrings, onDone: (Relative?) -> Unit) {
    var name by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    val ready = Relatives.of(name, number)
    val colors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = InkPrimary, unfocusedTextColor = InkPrimary, focusedBorderColor = AccentGreen,
        unfocusedBorderColor = BorderLight, cursorColor = AccentGreen, focusedLabelColor = InkMuted, unfocusedLabelColor = InkMuted,
    )
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text(es.name) }, singleLine = true, colors = colors, modifier = Modifier.weight(1f))
            OutlinedTextField(
                number, { number = it }, label = { Text(es.number) }, singleLine = true, colors = colors, modifier = Modifier.weight(1.2f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            )
        }
        Row {
            TextButton(onClick = { onDone(ready) }, enabled = ready != null) { Text(es.save, fontWeight = FontWeight.Bold, color = if (ready != null) AccentGreen else InkDim) }
            TextButton(onClick = { onDone(null) }) { Text(LocalStrings.current.cancel, color = InkMuted) }
        }
    }
}

/** Where the phone is, as its network says; then its SIM; then the language it is read in. */
private fun countryOf(context: Context, lang: Lang): String {
    val tm = context.getSystemService(TelephonyManager::class.java)
    return listOf(tm?.networkCountryIso, tm?.simCountryIso).firstOrNull { !it.isNullOrBlank() }?.uppercase()
        ?: if (lang == Lang.ES) "ES" else "FR"
}

private fun isEmergency(context: Context, number: String): Boolean =
    number == "112" || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && runCatching {
        context.getSystemService(TelephonyManager::class.java).isEmergencyNumber(number)
    }.getOrDefault(false))

private fun dial(context: Context, number: String, direct: Boolean) {
    val to = Uri.fromParts("tel", number, null)
    val keypad = Intent(Intent.ACTION_DIAL, to).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val first = if (direct) Intent(Intent.ACTION_CALL, to).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else keypad
    // A call that cannot start still leaves the number typed on the keypad.
    runCatching { context.startActivity(first) }.onFailure { runCatching { context.startActivity(keypad) } }
}
