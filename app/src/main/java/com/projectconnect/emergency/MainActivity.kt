package com.projectconnect.emergency

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.projectconnect.emergency.Backend.int
import com.projectconnect.emergency.Backend.list
import com.projectconnect.emergency.Backend.str
import com.projectconnect.emergency.Backend.strings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ensureChannels(this)
        setContent { AppTheme { Root() } }
    }
}

private fun openAlertScreen(ctx: Context) = ctx.startActivity(
    Intent(ctx, AlarmActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
)

@Composable
fun Root() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs.get(ctx) }
    var role by remember { mutableStateOf(prefs.role) }
    var updateUrl by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        if (!Backend.demo) {
            try {
                val r = Backend.call("checkUpdate", emptyMap())
                val latest = r.int("versionCode")
                val url = r.str("apkUrl")
                val current = ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode.toInt()
                if (latest > current && url.isNotBlank()) updateUrl = url
            } catch (_: Exception) { }
        }
    }

    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    LaunchedEffect(role) {
        val want = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33) want.add(Manifest.permission.POST_NOTIFICATIONS)
        if (role == Role.STUDENT) {
            want.add(if (Build.VERSION.SDK_INT >= 30) Manifest.permission.READ_PHONE_NUMBERS else Manifest.permission.READ_PHONE_STATE)
        }
        if (role == Role.FACULTY) {
            want.add(Manifest.permission.ACCESS_FINE_LOCATION)
            want.add(Manifest.permission.ACCESS_COARSE_LOCATION)
            want.add(Manifest.permission.READ_CONTACTS)
        }
        val missing = want.filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty() && role != Role.NONE) perms.launch(missing.toTypedArray())
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            DemoBanner()
            Box(Modifier.weight(1f)) {
                when (role) {
                    Role.STUDENT -> StudentScreen { prefs.role = Role.NONE; role = Role.NONE }
                    Role.FACULTY -> FacultyScreen { prefs.role = Role.NONE; role = Role.NONE }
                    else -> RolePicker { prefs.role = it; role = it }
                }
            }
        }
    }

    if (updateUrl.isNotEmpty()) AlertDialog(
        onDismissRequest = { updateUrl = "" },
        title = { Text("Update Available") },
        text = { Text("A newer version of Project Connect is available. Tap Update to download and install it.") },
        confirmButton = {
            TextButton(onClick = {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(updateUrl)))
                updateUrl = ""
            }) { Text("Update Now") }
        },
        dismissButton = { TextButton(onClick = { updateUrl = "" }) { Text("Later") } }
    )
}

@Composable
private fun RoleCard(title: String, text: String, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(), elevation = CardDefaults.cardElevation(3.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(20.dp)) {
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Indigo)
            Text(text, color = Color.DarkGray)
        }
    }
}

@Composable
fun RolePicker(onPick: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Header("Project Connect", "Class alerts that cannot be missed")
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text("Who are you?", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            RoleCard("I am a Student", "No login needed. Just enter your phone number once to receive alerts.") { onPick(Role.STUDENT) }
            RoleCard("I am Faculty", "Login to manage contact groups and send alerts to students.") { onPick(Role.FACULTY) }
        }
    }
}

// ---------------------------------------------------------------- STUDENT (NO LOGIN)

@Suppress("MissingPermission", "DEPRECATION")
fun detectSimPhone(ctx: Context): String {
    val perm = if (Build.VERSION.SDK_INT >= 30) Manifest.permission.READ_PHONE_NUMBERS else Manifest.permission.READ_PHONE_STATE
    if (ContextCompat.checkSelfPermission(ctx, perm) != PackageManager.PERMISSION_GRANTED) return ""
    return try {
        val tm = ctx.getSystemService(Context.TELEPHONY_SERVICE) as android.telephony.TelephonyManager
        normalizePhone(tm.line1Number ?: "").takeIf { it.length >= 7 } ?: ""
    } catch (_: Exception) { "" }
}

@Composable
fun StudentScreen(onSwitchRole: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs.get(ctx) }
    val scope = rememberCoroutineScope()
    var phone by remember { mutableStateOf(prefs.phone.ifBlank { detectSimPhone(ctx) }) }
    var registered by remember { mutableStateOf(prefs.registered) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        Header("Student", if (registered) "Alerts active for ${prefs.phone}" else "One-time setup (no login)")
        Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(phone, { phone = it }, label = { Text("Your phone number") },
                        placeholder = { Text("e.g. 9876543210") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(
                        enabled = !busy && normalizePhone(phone).length >= 7,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        onClick = {
                            busy = true; error = ""
                            scope.launch {
                                try {
                                    val norm = normalizePhone(phone)
                                    Backend.call("registerStudent", mapOf("phone" to norm, "token" to Backend.token()))
                                    prefs.phone = norm; prefs.registered = true
                                    registered = true
                                } catch (e: Exception) { error = "Setup failed: ${e.message}. Check internet." }
                                busy = false
                            }
                        }
                    ) { Text(if (busy) "Activating…" else if (registered) "Update phone number" else "Activate Alerts") }
                    if (error.isNotEmpty()) Text(error, color = Alert)
                }
            }

            if (registered) Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9))) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, null, tint = Ok)
                    Spacer(Modifier.width(10.dp))
                    Text("All set! You will receive faculty alerts on ${prefs.phone}, even when the app is closed.")
                }
            }

            OutlinedButton(
                onClick = {
                    showAlert(ctx, "", "URGENT: Prof. Kumar",
                        "Urgent: please report to the department immediately.\n\nLocation: Anna Nagar, Chennai", true)
                    openAlertScreen(ctx)
                },
                modifier = Modifier.fillMaxWidth().height(50.dp), border = BorderStroke(1.dp, Alert)
            ) { Text("Preview an URGENT alert on my phone", color = Alert) }

            Text("Tips: allow notifications and do not force-stop the app. On Xiaomi/Oppo/Vivo/Samsung set battery usage " +
                "for this app to 'Unrestricted'.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            TextButton(onClick = onSwitchRole) { Text("Switch role") }
        }
    }
}

// ---------------------------------------------------------------- FACULTY

@Composable
fun FacultyScreen(onSwitchRole: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs.get(ctx) }
    val scope = rememberCoroutineScope()
    var loggedIn by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf(prefs.facultyCode) }
    var name by remember { mutableStateOf(prefs.name) }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var groups by remember { mutableStateOf(prefs.loadGroups()) }

    fun updateGroups(newList: List<SavedGroup>) {
        groups = newList
        prefs.saveGroups(newList)
    }

    if (!loggedIn) {
        Column(Modifier.fillMaxSize()) {
            Header("Faculty login", "Only faculty with the code can send alerts")
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(name, { name = it }, label = { Text("Your name (shown to students)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(code, { code = it }, label = { Text("Faculty code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Button(enabled = !busy && code.isNotBlank() && name.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().height(50.dp), onClick = {
                                busy = true; error = ""
                                scope.launch {
                                    try {
                                        Backend.call("verifyFaculty", mapOf("code" to code.trim()))
                                        prefs.facultyCode = code.trim(); prefs.name = name.trim()
                                        loggedIn = true
                                    } catch (e: Exception) { error = e.message ?: "Login failed" }
                                    busy = false
                                }
                            }) { Text(if (busy) "Checking…" else "Login") }
                        if (Backend.demo) Text("Demo mode: any code works.", style = MaterialTheme.typography.bodySmall)
                        if (error.isNotEmpty()) Text(error, color = Alert)
                    }
                }
                TextButton(onClick = onSwitchRole) { Text("Switch role") }
            }
        }
        return
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, icon = { Icon(Icons.Default.Notifications, null) }, label = { Text("Send") })
                NavigationBarItem(tab == 1, { tab = 1 }, icon = { Icon(Icons.Default.Person, null) }, label = { Text("Groups") })
                NavigationBarItem(tab == 2, { tab = 2 }, icon = { Icon(Icons.Default.CheckCircle, null) }, label = { Text("History") })
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Header(when (tab) { 0 -> "Send alert"; 1 -> "Saved groups"; else -> "History" }, "Logged in as ${prefs.name}")
            Box(Modifier.weight(1f)) {
                when (tab) {
                    0 -> SendTab(prefs.facultyCode, prefs.name, groups)
                    1 -> GroupsTab(groups, ::updateGroups)
                    else -> HistoryTab(prefs.facultyCode)
                }
            }
            TextButton(onClick = onSwitchRole, Modifier.align(Alignment.CenterHorizontally)) { Text("Logout") }
        }
    }
}

private val templates = listOf(
    "Assignment due" to "Reminder: your assignment is due soon. Please submit on time.",
    "Class cancelled" to "Today's class is cancelled.",
    "Urgent meeting" to "Urgent: please report to the department immediately.",
    "Task update" to "New task posted. Please check and start working on it."
)

@Composable
fun SendTab(code: String, facultyName: String, groups: List<SavedGroup>) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedGroup by remember { mutableStateOf("ALL") }
    var message by remember { mutableStateOf("") }
    var urgent by remember { mutableStateOf(true) }
    var withLocation by remember { mutableStateOf(true) }
    var test by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }

    val targetPhones = remember(selectedGroup, groups) {
        if (selectedGroup == "ALL") groups.flatMap { it.contacts }.map { it.phone }.distinct()
        else groups.firstOrNull { it.name == selectedGroup }?.contacts?.map { it.phone }?.distinct() ?: emptyList()
    }

    fun send() {
        busy = true; result = ""
        scope.launch {
            try {
                val place = if (withLocation) currentPlaceName(ctx) else null
                val body = message.trim() + if (withLocation) "\n\nLocation: " + (place ?: "unavailable") else ""
                if (test) {
                    showAlert(ctx, "", "TEST: $facultyName", body, urgent)
                    openAlertScreen(ctx)
                    result = "TEST MODE: shown on this phone only. Nothing was sent.\n\n$body"
                } else {
                    val r = Backend.call("sendAlertToPhones", mapOf(
                        "code" to code, "groupName" to selectedGroup, "phones" to targetPhones,
                        "message" to body, "urgent" to urgent, "from" to facultyName))
                    if (Backend.demo) {
                        showAlert(ctx, "", if (urgent) "URGENT: $facultyName" else "Message from $facultyName", body, urgent)
                        openAlertScreen(ctx)
                    }
                    result = "Sent to ${r.int("sent")} of ${r.int("matched")} active students " +
                        "(out of ${r.int("total")} numbers in $selectedGroup).\n\n$body"
                }
            } catch (e: Exception) { result = "Failed: ${e.message}" }
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = if (test) Color(0xFFFFF3E0) else Color(0xFFFFEBEE))) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (test) "TEST MODE" else "LIVE MODE", fontWeight = FontWeight.Bold)
                    Text(if (test) "Alert appears only on this phone." else "Students will really receive this.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(test, { test = it })
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("1. Who gets it? (${targetPhones.size} numbers)", fontWeight = FontWeight.SemiBold)
                if (groups.isEmpty()) {
                    Text("No saved groups yet. Open the Groups tab to import contacts or paste an Excel list.",
                        color = Alert, style = MaterialTheme.typography.bodySmall)
                } else {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val allCount = groups.flatMap { it.contacts }.map { it.phone }.distinct().size
                        FilterChip(selectedGroup == "ALL", { selectedGroup = "ALL" }, label = { Text("ALL ($allCount)") })
                        groups.forEach { g ->
                            FilterChip(selectedGroup == g.name, { selectedGroup = g.name },
                                label = { Text("${g.name} (${g.contacts.size})") })
                        }
                    }
                }
                Text("2. Message", fontWeight = FontWeight.SemiBold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    templates.forEach { (t, m) -> AssistChip(onClick = { message = m }, label = { Text(t) }) }
                }
                OutlinedTextField(message, { message = it }, placeholder = { Text("Type your message…") },
                    minLines = 3, modifier = Modifier.fillMaxWidth())
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("3. Options", fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (urgent) "Urgent alert" else "Normal message", fontWeight = FontWeight.Medium)
                        Text(if (urgent) "Flash + vibrate + loud alarm" else "Loud notification only",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(urgent, { urgent = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Add my location", fontWeight = FontWeight.Medium)
                        Text("Adds \"Location: area, city\" at the end", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(withLocation, { withLocation = it })
                }
            }
        }

        Button(
            enabled = !busy && message.isNotBlank() && (test || targetPhones.isNotEmpty()),
            modifier = Modifier.fillMaxWidth().height(58.dp),
            colors = ButtonDefaults.buttonColors(containerColor = if (test) Indigo else Alert),
            onClick = { if (test) send() else confirm = true }
        ) { Text(if (busy) "Working…" else if (test) "SEND TEST" else "SEND ALERT NOW", fontSize = 18.sp, fontWeight = FontWeight.Bold) }

        if (result.isNotEmpty()) Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8EAF6))) {
            Text(result, Modifier.padding(14.dp))
        }
    }

    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Send to $selectedGroup (${targetPhones.size} numbers)?") },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = { confirm = false; send() }) { Text("SEND NOW", color = Alert) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } }
    )
}

@Composable
fun GroupsTab(groups: List<SavedGroup>, onUpdate: (List<SavedGroup>) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var editingGroup by remember { mutableStateOf<String?>(null) }
    var showNewGroup by remember { mutableStateOf(false) }
    var showPaste by remember { mutableStateOf(false) }
    var showAddOne by remember { mutableStateOf(false) }

    val current = groups.firstOrNull { it.name == editingGroup }
    if (current != null) {
        fun replaceContacts(list: List<SavedContact>) {
            val merged = list.distinctBy { it.phone }
            onUpdate(groups.map { if (it.name == current.name) it.copy(contacts = merged) else it })
        }

        Column(Modifier.fillMaxSize().padding(12.dp)) {
            TextButton(onClick = { editingGroup = null }) { Text("< Back to groups") }
            Text("${current.name} (${current.contacts.size} contacts)", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = { showAddOne = true }) { Text("Add") }
                OutlinedButton(onClick = { showPaste = true }) { Text("Paste Excel") }
                OutlinedButton(onClick = {
                    scope.launch {
                        val imported = readDeviceContacts(ctx)
                        if (imported.isEmpty()) Toast.makeText(ctx, "No contacts found or permission denied", Toast.LENGTH_SHORT).show()
                        else {
                            replaceContacts(current.contacts + imported)
                            Toast.makeText(ctx, "Imported ${imported.size} contacts", Toast.LENGTH_SHORT).show()
                        }
                    }
                }) { Text("Phone Contacts") }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            LazyColumn {
                items(current.contacts, key = { it.phone }) { c ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.name, fontWeight = FontWeight.Medium)
                            Text(c.phone, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                        IconButton(onClick = { replaceContacts(current.contacts.filterNot { it.phone == c.phone }) }) {
                            Icon(Icons.Default.Delete, "Delete")
                        }
                    }
                    HorizontalDivider()
                }
            }
        }

        if (showAddOne) {
            var cName by remember { mutableStateOf("") }
            var cPhone by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showAddOne = false },
                title = { Text("Add contact") },
                text = {
                    Column {
                        OutlinedTextField(cName, { cName = it }, label = { Text("Name") }, singleLine = true)
                        OutlinedTextField(cPhone, { cPhone = it }, label = { Text("Phone") }, singleLine = true)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val p = normalizePhone(cPhone)
                        if (p.length >= 7) {
                            replaceContacts(current.contacts + SavedContact(cName.ifBlank { p }, p))
                            showAddOne = false
                        } else Toast.makeText(ctx, "Enter valid phone", Toast.LENGTH_SHORT).show()
                    }) { Text("Save") }
                },
                dismissButton = { TextButton(onClick = { showAddOne = false }) { Text("Cancel") } }
            )
        }

        if (showPaste) {
            var text by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showPaste = false },
                title = { Text("Paste Excel / CSV") },
                text = {
                    Column {
                        Text("One per line: Name,Phone (or just Phone)", style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(text, { text = it }, modifier = Modifier.height(200.dp))
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val added = text.lines().mapNotNull { line ->
                            val parts = line.split(',', '\t', ';').map { it.trim() }.filter { it.isNotEmpty() }
                            when {
                                parts.size >= 2 -> normalizePhone(parts[1]).takeIf { it.length >= 7 }?.let { SavedContact(parts[0], it) }
                                parts.size == 1 -> normalizePhone(parts[0]).takeIf { it.length >= 7 }?.let { SavedContact(it, it) }
                                else -> null
                            }
                        }
                        replaceContacts(current.contacts + added)
                        Toast.makeText(ctx, "Added ${added.size} contacts", Toast.LENGTH_SHORT).show()
                        showPaste = false
                    }) { Text("Import") }
                },
                dismissButton = { TextButton(onClick = { showPaste = false }) { Text("Cancel") } }
            )
        }
        return
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Button(onClick = { showNewGroup = true }, modifier = Modifier.fillMaxWidth()) { Text("+ Create New Group") }
        Spacer(Modifier.height(8.dp))
        if (groups.isEmpty()) Text("No groups yet. Create one (e.g. CSE-A) and add contacts.", Modifier.padding(16.dp))
        LazyColumn {
            items(groups, key = { it.name }) { g ->
                Card(onClick = { editingGroup = g.name }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(g.name, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Text("${g.contacts.size} contacts", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                        IconButton(onClick = { onUpdate(groups.filterNot { it.name == g.name }) }) {
                            Icon(Icons.Default.Delete, "Delete group")
                        }
                    }
                }
            }
        }
    }

    if (showNewGroup) {
        var gName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewGroup = false },
            title = { Text("New group") },
            text = { OutlinedTextField(gName, { gName = it }, label = { Text("Group name (e.g. CSE-A)") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    val n = gName.trim()
                    if (n.isNotEmpty() && groups.none { it.name.equals(n, ignoreCase = true) }) {
                        onUpdate(groups + SavedGroup(n, emptyList()))
                        editingGroup = n
                        showNewGroup = false
                    }
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewGroup = false }) { Text("Cancel") } }
        )
    }
}

suspend fun readDeviceContacts(ctx: Context): List<SavedContact> = withContext(Dispatchers.IO) {
    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
        return@withContext emptyList()
    val list = mutableListOf<SavedContact>()
    ctx.contentResolver.query(
        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
        arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
        null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
    )?.use { c ->
        while (c.moveToNext()) {
            val name = c.getString(0) ?: ""
            val phone = normalizePhone(c.getString(1) ?: "")
            if (phone.length >= 7) list.add(SavedContact(name.ifBlank { phone }, phone))
        }
    }
    list.distinctBy { it.phone }
}

@Composable
fun HistoryTab(code: String) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var alerts by remember { mutableStateOf<List<Map<String, Any?>>>(emptyList()) }
    var detail by remember { mutableStateOf<Map<String, Any?>?>(null) }
    var loading by remember { mutableStateOf(true) }

    fun refresh() = scope.launch {
        loading = true
        try { alerts = Backend.call("listAlerts", mapOf("code" to code)).list("alerts") }
        catch (e: Exception) { Toast.makeText(ctx, e.message, Toast.LENGTH_SHORT).show() }
        loading = false
    }
    LaunchedEffect(Unit) { refresh() }

    if (detail != null) {
        val d = detail!!
        Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(onClick = { detail = null }) { Text("< Back to list") }
            Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(14.dp)) {
                    Text(d.str("message"))
                    Spacer(Modifier.height(8.dp))
                    Text("Sent to ${d.int("sent")} of ${d.int("matched")} active (${d.int("total")} in group)", fontWeight = FontWeight.Bold)
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9))) {
                Column(Modifier.padding(14.dp)) {
                    Text("Seen (${d.strings("seen").size})", color = Ok, fontWeight = FontWeight.Bold)
                    Text(d.strings("seen").joinToString(", ").ifEmpty { "-" })
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE))) {
                Column(Modifier.padding(14.dp)) {
                    Text("Not seen yet (${d.strings("unseen").size})", color = Alert, fontWeight = FontWeight.Bold)
                    Text(d.strings("unseen").joinToString(", ").ifEmpty { "-" })
                }
            }
            OutlinedButton(onClick = {
                scope.launch {
                    try { detail = Backend.call("getAlertStatus", mapOf("code" to code, "alertId" to d.str("id"))) }
                    catch (_: Exception) { }
                }
            }) { Text("Refresh") }
        }
        return
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        OutlinedButton(onClick = { refresh() }) { Text(if (loading) "Loading…" else "Refresh") }
        if (!loading && alerts.isEmpty()) Text("No alerts sent yet.", Modifier.padding(16.dp))
        LazyColumn {
            items(alerts, key = { it.str("id") }) { a ->
                Card(
                    onClick = {
                        scope.launch {
                            try { detail = Backend.call("getAlertStatus", mapOf("code" to code, "alertId" to a.str("id"))) }
                            catch (e: Exception) { Toast.makeText(ctx, e.message, Toast.LENGTH_SHORT).show() }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        val t = (a["createdAt"] as? Number)?.toLong() ?: 0L
                        Text(DateFormat.getDateTimeInstance().format(Date(t)) + "   [${a.str("group")}]", fontWeight = FontWeight.Bold)
                        Text(a.str("message"), maxLines = 2, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(4.dp))
                        Text("Sent ${a.int("sent")}/${a.int("total")}   |   Seen ${a.int("seenCount")}",
                            style = MaterialTheme.typography.labelMedium, color = Indigo)
                    }
                }
            }
        }
    }
}
