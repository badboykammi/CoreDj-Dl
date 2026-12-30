package com.coredj.dl.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.coredj.dl.Link
import com.coredj.dl.R
import com.coredj.dl.Session
import com.coredj.dl.Status
import com.coredj.dl.net.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable fun SignIn(s: Session) {
    var user by rememberSaveable { mutableStateOf(s.user) }
    var pass by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    val ready = user.isNotBlank() && pass.isNotEmpty()
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 20.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("CoreDJ", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onBackground)
        Text("Sign in to Soulseek. If the username is new, Soulseek creates the account for you.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text("Username") }, singleLine = true,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Text, ImeAction.Next))
        OutlinedTextField(pass, { pass = it }, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true,
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { TextButton({ show = !show }) { Text(if (show) "Hide" else "Show") } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions { if (ready) s.signIn(user, pass) })
        if (s.problem.isNotEmpty()) Text(s.problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        Button({ s.signIn(user, pass) }, Modifier.fillMaxWidth().height(50.dp), enabled = ready) { Text("Sign in") }
        Text("Soulseek sends passwords without encryption, so use one you don't use anywhere else. It's stored encrypted on this phone.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("Only download and share music you have the right to.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable fun LinkBanner(s: Session) {
    if (s.link == Link.Online) return
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(start = 20.dp, end = 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (s.link == Link.Connecting) "Connecting to Soulseek…" else s.problem.ifEmpty { "Not connected." }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (s.link == Link.Offline) TextButton({ s.connect() }) { Text("Reconnect") }
    }
}

@Composable private fun Field(text: String, set: (String) -> Unit, go: () -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        text, set, Modifier.fillMaxWidth(), placeholder = { Text("Search music…") }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge,
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = { if (text.isNotEmpty()) IconButton({ set("") }) { Icon(Icons.Filled.Clear, "Clear") } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { focus.clearFocus(); go() },
    )
}

@Composable fun Home(s: Session, nav: Nav) {
    var q by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    fun go(x: String) { if (x.isNotBlank()) { focus.clearFocus(); s.find(x); nav.go(Screen.Results) } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        LinkBanner(s)
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 36.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("CoreDJ", style = MaterialTheme.typography.headlineLarge)
                    Field(q, { q = it }) { go(q) }
                    Button({ go(q) }, Modifier.fillMaxWidth().height(48.dp), enabled = q.isNotBlank() && s.link == Link.Online) { Text("Search") }
                }
            }
            if (s.prefs.recent.isNotEmpty()) {
                item { Section("Recent searches") }
                itemsIndexed(s.prefs.recent) { _, r ->
                    Row(Modifier.fillMaxWidth().clickable { go(r) }.heightIn(min = 48.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(r, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton({ s.prefs.recent = s.prefs.recent - r }) { Icon(Icons.Filled.Clear, "Remove $r", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}

enum class Sort(val label: String) { Best("Best match"), Quality("Quality"), Bitrate("Bitrate"), Size("File size"), Available("Availability") }
enum class Grade(val label: String) { Any("Any"), High("320 kbps and up"), Lossless("Lossless only") }

/** What the filter sheet holds, on top of the formats and bitrate allowed in Settings. */
data class Filters(val formats: Set<Int> = setOf(0, 1, 2), val grade: Grade = Grade.Any, val freeOnly: Boolean = false, val minMb: Int = 0, val maxMb: Int = 0) {
    val count get() = listOf(formats.size < 3, grade != Grade.Any, freeOnly, minMb > 0, maxMb > 0).count { it }
    fun pass(t: Track) = t.format in formats && (!freeOnly || t.free) &&
        (grade == Grade.Any || t.format != 0 || grade == Grade.High && t.bitrate >= 320) &&
        (minMb == 0 || t.size >= minMb * 1_000_000L) && (maxMb == 0 || t.size <= maxMb * 1_000_000L)
}

private fun order(sort: Sort): Comparator<Track> {
    val best = compareByDescending<Track> { it.score }
    return when (sort) {
        Sort.Best -> best
        // The score holds quality in bits 40 to 49.
        Sort.Quality -> compareByDescending<Track> { it.score shr 40 and 1023 }.then(best)
        Sort.Bitrate -> compareByDescending<Track> { if (it.bitrate > 0) it.bitrate.toLong() else if (it.secs > 0) it.size * 8 / it.secs / 1000 else 0 }.then(best)
        Sort.Size -> compareByDescending<Track> { it.size }.then(best)
        Sort.Available -> compareByDescending<Track> { it.free }.thenBy { it.queue }.then(best)
    }
}

@Composable fun Results(s: Session, nav: Nav) {
    val search = s.search ?: return Empty("No search yet", "Go back and search for a track.")
    var filters by remember { mutableStateOf(Filters()) }
    var sort by rememberSaveable { mutableStateOf(Sort.Best) }
    var sheet by remember { mutableStateOf(false) }
    var sorting by remember { mutableStateOf(false) }
    var list by remember(search) { mutableStateOf<List<Track>>(emptyList()) }
    var kept by remember(search) { mutableIntStateOf(0) }
    val p = s.prefs
    val allowed = setOfNotNull(0.takeIf { p.mp3 }, 1.takeIf { p.flac }, 2.takeIf { p.aiff })
    val floor = p.minBitrate
    LaunchedEffect(search, search.version, filters, sort, allowed, floor) {
        // Answers arrive in bursts; one sort per burst keeps scrolling smooth.
        if (list.isNotEmpty()) delay(250)
        val copy = search.tracks.toList()
        val (n, out) = withContext(Dispatchers.Default) {
            val ok = copy.filter { it.format in allowed && (it.format != 0 || floor == 0 || it.bitrate >= floor) }
            ok.size to ok.filter(filters::pass).sortedWith(order(sort))
        }
        kept = n
        list = out
    }
    Column(Modifier.fillMaxSize()) {
        Bar(search.query, nav::back) {
            Box {
                IconButton({ sorting = true }) { Icon(painterResource(R.drawable.ic_sort), "Sort, now ${sort.label}") }
                DropdownMenu(sorting, { sorting = false }) {
                    Sort.entries.forEach { o ->
                        DropdownMenuItem({ Text(o.label) }, { sort = o; sorting = false }, trailingIcon = { if (o == sort) Icon(Icons.Filled.Check, "Selected") })
                    }
                }
            }
            IconButton({ sheet = true }) { Icon(painterResource(R.drawable.ic_filter), if (filters.count > 0) "Filter, ${filters.count} on" else "Filter", tint = if (filters.count > 0) formatColor(1) else MaterialTheme.colorScheme.onBackground) }
        }
        LinkBanner(s)
        if (search.running) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, trackColor = MaterialTheme.colorScheme.outlineVariant) else Rule()
        Text(
            if (search.offered == 0) (if (search.running) "Asking the network…" else "") else "${list.size} of ${search.offered} files shown" + if (kept > list.size) ", ${kept - list.size} hidden by your filter" else "",
            Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (list.isEmpty() && !search.running) {
            when {
                kept > 0 -> Empty("Your filter hides every result", "Change or reset the filter to see $kept files.")
                search.offered > 0 -> Empty("No supported audio files found", "People have files for this search, but none are MP3, FLAC or AIFF files your settings allow.")
                else -> Empty("Nothing found", "Try fewer words, such as just the artist or title. You can also add it to your wishlist to keep looking.")
            }
            if (search.offered == 0 && search.query !in p.wishes) TextButton({ s.addWish(search.query); s.notice = "Added to wishlist" }, Modifier.padding(horizontal = 8.dp)) { Text("Add to wishlist") }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(list, key = { _, t -> System.identityHashCode(t) }) { _, t -> TrackRow(s, nav, t); Rule() }
        }
    }
    if (sheet) FilterSheet(filters, { filters = it }) { sheet = false }
}

@Composable private fun TrackRow(s: Session, nav: Nav, t: Track) {
    var open by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val clip = LocalClipboardManager.current
    val item = s.itemFor(t)
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Hide details" else "Show details") { open = !open }.height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(formatColor(t.format)))
        Column(Modifier.weight(1f).padding(start = 14.dp, top = 9.dp, bottom = 9.dp)) {
            Text(t.name, style = MaterialTheme.typography.bodyLarge.copy(fontFamily = Narrow, fontWeight = FontWeight.Medium), maxLines = if (open) 6 else 2, overflow = TextOverflow.Ellipsis)
            Text("${t.label} · ${size(t.size)}", style = MaterialTheme.typography.bodySmall, color = formatColor(t.format))
            Text(t.user + if (t.free) ", ready now" else if (t.queue > 0) ", ${t.queue} in queue" else ", busy", style = MaterialTheme.typography.bodySmall, color = dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (open) {
                if (t.secs > 0) Text("Length ${clock(t.secs.toLong())}", Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = dim)
                if (t.speed > 0) Text("Source speed ${size(t.speed)}/s", style = MaterialTheme.typography.bodySmall, color = dim)
                Button({ s.request(t) }, Modifier.padding(top = 10.dp)) { Text(if (item?.status == Status.Done) "Download again" else "Download") }
            }
        }
        when (item?.status) {
            null, Status.Failed, Status.Paused -> IconButton({ s.request(t) }, Modifier.align(Alignment.CenterVertically)) { Icon(painterResource(R.drawable.ic_download), "Download ${t.name}") }
            Status.Done -> Icon(Icons.Filled.Check, "Downloaded", Modifier.align(Alignment.CenterVertically).padding(12.dp), tint = formatColor(t.format))
            else -> Box(Modifier.align(Alignment.CenterVertically).size(48.dp).clickable(onClickLabel = "Open downloads") { nav.tab(Screen.Downloads) }, Alignment.Center) {
                if (item.status == Status.Active && item.size > 0) CircularProgressIndicator({ item.got.toFloat() / item.size }, Modifier.size(22.dp), color = formatColor(t.format), strokeWidth = 3.dp)
                else CircularProgressIndicator(Modifier.size(22.dp), color = dim, strokeWidth = 2.dp)
            }
        }
        Box(Modifier.align(Alignment.CenterVertically)) {
            IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "More for ${t.name}", tint = dim) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Copy filename") }, { clip.setText(AnnotatedString(t.name)); menu = false })
                DropdownMenuItem({ Text("Message ${t.user}") }, { menu = false; nav.go(Screen.Chat("@${t.user}")) })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable private fun FilterSheet(f: Filters, set: (Filters) -> Unit, close: () -> Unit) = ModalBottomSheet(close, containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Format", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Session.FORMATS.forEachIndexed { i, n -> FilterChip(i in f.formats, { set(f.copy(formats = if (i in f.formats) f.formats - i else f.formats + i)) }, { Text(n) }) }
        }
        Text("Quality", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Grade.entries.forEach { g -> FilterChip(f.grade == g, { set(f.copy(grade = g)) }, { Text(g.label) }) } }
        Text("Availability", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!f.freeOnly, { set(f.copy(freeOnly = false)) }, { Text("Any") })
            FilterChip(f.freeOnly, { set(f.copy(freeOnly = true)) }, { Text("Ready now") })
        }
        Text("File size in MB", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val keys = KeyboardOptions(keyboardType = KeyboardType.Number)
            fun n(x: String) = x.filter(Char::isDigit).take(5).toIntOrNull() ?: 0
            OutlinedTextField(if (f.minMb > 0) "${f.minMb}" else "", { set(f.copy(minMb = n(it))) }, Modifier.weight(1f), label = { Text("Minimum") }, singleLine = true, keyboardOptions = keys)
            OutlinedTextField(if (f.maxMb > 0) "${f.maxMb}" else "", { set(f.copy(maxMb = n(it))) }, Modifier.weight(1f), label = { Text("Maximum") }, singleLine = true, keyboardOptions = keys)
        }
        Row { TextButton({ set(Filters()) }, enabled = f.count > 0) { Text("Reset") }; TextButton(close) { Text("Show results") } }
    }
}

@Composable fun Wishlist(s: Session, nav: Nav) {
    var q by rememberSaveable { mutableStateOf("") }
    fun add() { s.addWish(q); q = "" }
    Column(Modifier.fillMaxSize()) {
        Bar("Wishlist", nav::back)
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(q, { q = it }, Modifier.weight(1f), placeholder = { Text("Artist or track") }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions { add() })
            TextButton({ add() }, enabled = q.isNotBlank()) { Text("Add") }
        }
        if (s.prefs.wishes.isEmpty()) Empty("Nothing on your wishlist", "Add music you can't find. CoreDJ searches for it every few minutes while it's connected.")
        LazyColumn { itemsIndexed(s.prefs.wishes) { _, w ->
            val hit = s.wishHits[w]
            hit?.version
            val n = hit?.tracks?.size ?: 0
            Entry(w, if (hit == null) "Not searched yet" else if (n == 0) "Nothing found so far" else "$n files found", if (n > 0) ({ s.search = hit; nav.go(Screen.Results) }) else null) {
                IconButton({ s.removeWish(w) }) { Icon(Icons.Filled.Clear, "Remove $w") }
            }
            Rule()
        } }
    }
}
