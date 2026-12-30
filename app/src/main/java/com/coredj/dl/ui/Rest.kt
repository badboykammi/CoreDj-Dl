package com.coredj.dl.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.coredj.dl.BuildConfig
import com.coredj.dl.Duplicate
import com.coredj.dl.Item
import com.coredj.dl.Link
import com.coredj.dl.R
import com.coredj.dl.Session
import com.coredj.dl.Status
import com.coredj.dl.Theme

private fun launch(c: Context, s: Session, i: Intent, otherwise: String) = try {
    c.startActivity(i)
} catch (e: ActivityNotFoundException) { s.notice = otherwise } catch (e: SecurityException) { s.notice = otherwise }

@Composable fun Downloads(s: Session, nav: Nav) {
    var doomed by remember { mutableStateOf<Item?>(null) }
    val active = s.items.filter { it.status == Status.Active || it.status == Status.Saving }
    val queued = s.items.filter { it.status in listOf(Status.Waiting, Status.Asking, Status.Queued, Status.Paused) }
    val failed = s.items.filter { it.status == Status.Failed }
    val done = s.items.filter { it.status == Status.Done }.reversed()
    Column(Modifier.fillMaxSize()) {
        Bar("Downloads") { if (done.isNotEmpty()) TextButton({ s.clearDone() }) { Text("Clear completed") } }
        LinkBanner(s)
        if (s.prefs.wifiOnly && s.metered() && queued.isNotEmpty()) Text("Waiting for Wi-Fi. You can change this in Settings.", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall)
        if (s.items.isEmpty()) Empty("No downloads yet", "Search for a track, then tap the arrow beside it. It lands in ${s.storage.label(s.prefs.destination)}.")
        LazyColumn(Modifier.fillMaxSize()) {
            for ((title, list) in listOf("Active" to active, "Queued" to queued, "Failed" to failed, "Completed" to done)) if (list.isNotEmpty()) {
                item(title) { Section(title) }
                items(list, { it.id }) { DownloadRow(s, it) { x -> doomed = x }; Rule() }
            }
        }
    }
    doomed?.let { x ->
        AlertDialog({ doomed = null }, title = { Text("Delete this file?") }, text = { Text("${x.name} will be deleted from your phone. This can't be undone.") },
            confirmButton = { TextButton({ s.deleteFile(x); doomed = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ doomed = null }) { Text("Keep") } })
    }
}

@Composable private fun DownloadRow(s: Session, it: Item, delete: (Item) -> Unit) {
    val c = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val color = formatColor(it.format)
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val some = "${size(it.got)} / ${size(it.size)}"
    val percent = if (it.size > 0) it.got * 100 / it.size else 0
    val line = when (it.status) {
        Status.Waiting -> "Waiting" + if (it.got > 0) ", $percent% saved" else ""
        Status.Asking -> "Asking ${it.user}…"
        Status.Queued -> if (it.place > 0) "Number ${it.place} in ${it.user}'s queue" else "In ${it.user}'s queue"
        Status.Active -> "$percent%, $some" + if (it.speed > 0) ", ${size(it.speed)}/s, ${clock((it.size - it.got) / it.speed)} left" else ""
        Status.Paused -> "Paused at $percent%, $some"
        Status.Saving -> "Checking and saving…"
        Status.Done -> "${it.label} · ${size(it.size)}"
        Status.Failed -> it.why.ifEmpty { "Download failed." }
    }
    fun open() = launch(c, s, s.storage.open(Uri.parse(it.uri), it.format), "No app on this phone can open ${Session.FORMATS[it.format]} files.")
    Row(Modifier.fillMaxWidth().then(if (it.status == Status.Done) Modifier.clickable(onClickLabel = "Open") { open() } else Modifier).height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(color))
        Column(Modifier.weight(1f).align(Alignment.CenterVertically).padding(start = 14.dp, top = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(it.name, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = Narrow, fontWeight = FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (it.status == Status.Active) LinearProgressIndicator({ if (it.size > 0) it.got.toFloat() / it.size else 0f }, Modifier.fillMaxWidth().height(3.dp), color = color, trackColor = MaterialTheme.colorScheme.outlineVariant, drawStopIndicator = {})
            Text(line, style = MaterialTheme.typography.bodySmall, color = if (it.status == Status.Failed) MaterialTheme.colorScheme.error else dim)
        }
        Row(Modifier.align(Alignment.CenterVertically)) {
            when (it.status) {
                Status.Waiting, Status.Asking, Status.Queued, Status.Active -> {
                    IconButton({ s.pause(it) }) { Icon(painterResource(R.drawable.ic_pause), "Pause ${it.name}") }
                    IconButton({ s.remove(it) }) { Icon(Icons.Filled.Clear, "Cancel ${it.name}", tint = dim) }
                }
                Status.Paused -> {
                    IconButton({ s.resume(it) }) { Icon(painterResource(R.drawable.ic_play), "Resume ${it.name}") }
                    IconButton({ s.remove(it) }) { Icon(Icons.Filled.Clear, "Cancel ${it.name}", tint = dim) }
                }
                Status.Failed -> {
                    IconButton({ s.resume(it) }) { Icon(Icons.Filled.Refresh, "Retry ${it.name}") }
                    IconButton({ s.remove(it) }) { Icon(Icons.Filled.Clear, "Remove ${it.name}", tint = dim) }
                }
                Status.Done -> Box {
                    IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "More for ${it.name}", tint = dim) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Open") }, { menu = false; open() })
                        DropdownMenuItem({ Text("Show in folder") }, { menu = false; launch(c, s, s.storage.openFolder(it.tree), "This phone can't open the folder directly. Look in ${s.storage.label(it.tree)}.") })
                        DropdownMenuItem({ Text("Remove from list") }, { menu = false; s.remove(it) })
                        DropdownMenuItem({ Text("Delete file", color = MaterialTheme.colorScheme.error) }, { menu = false; delete(it) })
                    }
                }
                Status.Saving -> Unit
            }
        }
    }
}

@Composable fun More(s: Session, nav: Nav) = Column(Modifier.fillMaxSize()) {
    Bar("More")
    val next: @Composable () -> Unit = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    Entry("Wishlist", if (s.prefs.wishes.isEmpty()) "Keep searching for hard-to-find music" else "${s.prefs.wishes.size} saved", { nav.go(Screen.Wishlist) }, next); Rule()
    Entry("Chat", "Rooms and private messages", { nav.go(Screen.Chats) }, next); Rule()
    Entry("Sharing", if (s.prefs.shareFolder.isEmpty()) "Not sharing anything" else "${s.sharedCount} files shared", { nav.go(Screen.Sharing) }, next); Rule()
    Entry("Settings", "Account, download folder, formats", { nav.go(Screen.Settings) }, next); Rule()
}

/** Opens Android's folder picker and keeps access to what the user picks. */
@Composable private fun folderPicker(write: Boolean, picked: (String) -> Unit): () -> Unit {
    val c = LocalContext.current
    val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or if (write) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0
    val l = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) { c.contentResolver.takePersistableUriPermission(uri, flags); picked(uri.toString()) }
    }
    return { l.launch(null) }
}

@Composable fun Sharing(s: Session, nav: Nav) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
    val pick = folderPicker(false) { s.shareFolder(it) }
    val on = s.prefs.shareFolder.isNotEmpty()
    Bar("Sharing", nav::back)
    Text("Soulseek works because people share. Many users limit or block people who share nothing. Only the MP3, FLAC and AIFF files inside the folder you choose are visible to others, and only while CoreDJ is connected.",
        Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Entry(if (on) "Shared folder" else "Choose a folder to share", if (on) s.storage.label(s.prefs.shareFolder) + if (s.scanning) ", scanning…" else ", ${s.sharedCount} files" else "Nothing is shared until you do", pick) { Icon(painterResource(R.drawable.ic_folder), null) }
    if (on) {
        Entry("Scan again", "After adding or removing files", { s.rescan() })
        Entry("Stop sharing", "", { s.shareFolder("") })
    }
    Text("Share only music you have the right to.", Modifier.padding(20.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable private fun <T> Choice(title: String, options: List<T>, now: T, label: (T) -> String, set: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Entry(title, label(now), { open = true })
    if (open) AlertDialog({ open = false }, title = { Text(title) }, confirmButton = { TextButton({ open = false }) { Text("Close") } }, text = {
        Column { options.forEach { o ->
            Row(Modifier.fillMaxWidth().clickable { set(o); open = false }, verticalAlignment = Alignment.CenterVertically) { RadioButton(o == now, { set(o); open = false }); Text(label(o)) }
        } }
    })
}

@Composable fun SettingsScreen(s: Session, nav: Nav) = Column(Modifier.fillMaxSize()) {
    val p = s.prefs
    val pick = folderPicker(true) { p.destination = it }
    Bar("Settings", nav::back)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Section("Soulseek account")
        Entry(s.user, when (s.link) { Link.Online -> "Connected"; Link.Connecting -> "Connecting…"; else -> s.problem.ifEmpty { "Not connected" } }) { TextButton({ s.signOut() }) { Text("Sign out") } }
        Section("Downloads")
        Entry("Download folder", s.storage.label(p.destination) + if (s.storage.available(p.destination)) "" else ", unavailable", pick) { Icon(painterResource(R.drawable.ic_folder), null) }
        if (p.destination.isNotEmpty()) Entry("Use Music/DJ Downloads", "", { p.destination = "" })
        Choice("Downloads at the same time", listOf(1, 2, 3, 5, 8), p.parallel, { "$it" }) { p.parallel = it; s.pump() }
        Choice("If a file already exists", Duplicate.entries, p.duplicate, { it.label }) { p.duplicate = it }
        Toggle("Wi-Fi only", "Don't start downloads on mobile data", p.wifiOnly) { p.wifiOnly = it; s.pump() }
        Section("Formats to show")
        Toggle("MP3", on = p.mp3) { p.mp3 = it }
        Toggle("FLAC", on = p.flac) { p.flac = it }
        Toggle("AIFF", "Includes AIF", p.aiff) { p.aiff = it }
        Choice("Minimum MP3 bitrate", listOf(0, 192, 256, 320), p.minBitrate, { if (it == 0) "Any, including unknown" else "$it kbps" }) { p.minBitrate = it }
        Section("App")
        Choice("Theme", Theme.entries, p.theme, { it.label }) { p.theme = it }
        Entry("Clear search history", "", { p.recent = emptyList(); s.notice = "Search history cleared" })
        Entry("Clear completed downloads from the list", "Your files stay on the phone", { s.clearDone(); s.notice = "List cleared" })
        Entry("Diagnostics", "Connection and error log", { nav.go(Screen.Diagnostics) })
        Entry("About CoreDJ", "Version ${BuildConfig.VERSION_NAME}. An unofficial Soulseek client, not affiliated with Soulseek.")
    }
}

@Composable fun Diagnostics(s: Session, nav: Nav) = Column(Modifier.fillMaxSize()) {
    val clip = LocalClipboardManager.current
    Bar("Diagnostics", nav::back) { TextButton({ clip.setText(AnnotatedString(s.logs.joinToString("\n"))); s.notice = "Log copied" }) { Text("Copy") } }
    Text("Your password is never written here.", Modifier.padding(horizontal = 20.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    LazyColumn(Modifier.padding(horizontal = 20.dp)) { items(s.logs.reversed()) { Text(it, Modifier.padding(vertical = 3.dp), style = MaterialTheme.typography.bodySmall) } }
}

@Composable fun Chats(s: Session, nav: Nav) {
    var q by rememberSaveable { mutableStateOf("") }
    val open = (s.joined.toList() + s.chats.keys.filter { it.startsWith("@") }).distinct()
    val found = s.rooms.filter { it.first !in s.joined && it.first.contains(q.trim(), true) }
    Column(Modifier.fillMaxSize()) {
        Bar("Chat", nav::back)
        LinkBanner(s)
        OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp), placeholder = { Text("Find a room, or type a username") }, singleLine = true)
        LazyColumn(Modifier.fillMaxSize()) {
            if (q.isNotBlank()) item { Entry("Message ${q.trim()}", "Private chat", { nav.go(Screen.Chat("@${q.trim()}")) }); Rule() }
            if (open.isNotEmpty()) {
                item { Section("Open") }
                items(open) { n -> Entry(n.removePrefix("@"), s.chats[n]?.lastOrNull()?.let { "${it.from}: ${it.text}" } ?: "No messages yet", { nav.go(Screen.Chat(n)) }); Rule() }
            }
            if (found.isNotEmpty()) item { Section("Rooms") }
            items(found) { (n, u) -> Entry(n, "$u people", { s.join(n); nav.go(Screen.Chat(n)) }); Rule() }
        }
    }
}

@Composable fun ChatRoom(s: Session, nav: Nav, name: String) {
    var text by rememberSaveable { mutableStateOf("") }
    val lines = s.chats[name] ?: emptyList()
    val at = rememberLazyListState()
    LaunchedEffect(lines.size) { if (lines.isNotEmpty()) at.animateScrollToItem(lines.lastIndex) }
    fun send() { s.say(name, text); text = "" }
    Column(Modifier.fillMaxSize().imePadding()) {
        Bar(name.removePrefix("@"), nav::back) { if (!name.startsWith("@")) TextButton({ s.leave(name); nav.back() }) { Text("Leave") } }
        Rule()
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), at) {
            if (lines.isEmpty()) item { Empty("No messages yet", if (name.startsWith("@")) "Say hello." else "New messages in this room appear here.") }
            items(lines) { l -> Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                Text(if (l.mine) "You" else l.from, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(l.text, style = MaterialTheme.typography.bodyLarge)
            } }
        }
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(text, { text = it }, Modifier.weight(1f), placeholder = { Text("Message") }, maxLines = 4, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions { send() })
            IconButton({ send() }, enabled = text.isNotBlank()) { Icon(Icons.AutoMirrored.Filled.Send, "Send") }
        }
    }
}
