package com.coredj.dl

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.coredj.dl.net.Client
import com.coredj.dl.net.Core
import com.coredj.dl.net.Host
import com.coredj.dl.net.Track
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class Link { SignedOut, Connecting, Online, Offline }
enum class Status { Waiting, Asking, Queued, Active, Paused, Saving, Done, Failed }

/** One download. Only its status and numbers change, by replacing the whole item. */
data class Item(
    val id: Int, val user: String, val raw: String, val name: String, val label: String, val format: Int, val size: Long,
    val status: Status = Status.Waiting, val got: Long = 0, val speed: Long = 0, val place: Int = 0,
    val why: String = "", val uri: String = "", val tree: String = "", val replace: Boolean = false,
) {
    /** The source has been asked, so this uses one of the simultaneous downloads. */
    val busy get() = status == Status.Asking || status == Status.Queued || status == Status.Active
    val unfinished get() = busy || status == Status.Waiting || status == Status.Saving
}

class Search(val token: Int, val query: String, val wish: Boolean) {
    val tracks = ArrayList<Track>()
    var offered by mutableStateOf(0)
    /** Bumped when [tracks] grows. */
    var version by mutableStateOf(0)
    var running by mutableStateOf(true)
}

class Line(val from: String, val text: String, val mine: Boolean)
class Clash(val track: Track, val existing: Existing)

/** The app's state and rules. State changes on the main thread; [Host] calls arrive on the network thread. */
class Session(private val context: Context, val prefs: Prefs, private val vault: Vault, val storage: Storage) : Host {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val parts = File(context.filesDir, "partial").apply { mkdirs() }
    private val ledger = File(context.filesDir, "downloads.json")
    private val client = Client(this)

    var link by mutableStateOf(Link.SignedOut); private set
    var user by mutableStateOf(""); private set
    var problem by mutableStateOf(""); private set
    var search by mutableStateOf<Search?>(null)
    private val searches = HashMap<Int, Search>()
    val wishHits = mutableStateMapOf<String, Search>()
    val items = mutableStateListOf<Item>()
    var clash by mutableStateOf<Clash?>(null)
    var notice by mutableStateOf("")
    val rooms = mutableStateListOf<Pair<String, Int>>()
    val joined = mutableStateListOf<String>()
    /** Messages by room name, or by "@user" for private chats. */
    val chats = mutableStateMapOf<String, List<Line>>()
    var sharedCount by mutableStateOf(0); private set
    var scanning by mutableStateOf(false); private set
    val logs = mutableStateListOf<String>()

    @Volatile private var shared: Map<String, SharedFile> = emptyMap()
    private var account: Account? = null
    private var reconnect: Job? = null
    private var attempts = 0
    private val rates = HashMap<Int, Pair<Long, Long>>()

    init {
        load()
        prefs.wishes.forEach { client.wish(it, true) }
        if (prefs.shareFolder.isNotEmpty()) rescan()
        vault.load()?.let { signIn(it.user, it.password) }
        context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            private var last: Network? = null
            override fun onAvailable(network: Network) { main.post {
                val moved = last != null && last != network
                last = network
                // The old connection is dead after moving between Wi-Fi and mobile data.
                if (link == Link.Offline) connect() else if (moved && link == Link.Online) client.disconnect()
                pump()
            } }
        })
    }

    // Account.

    fun signIn(name: String, password: String) {
        account = Account(name.trim(), password)
        user = name.trim()
        attempts = 0
        connect()
    }

    fun signOut() {
        account = null
        vault.clear()
        reconnect?.cancel()
        items.filter { it.busy }.forEach { pause(it) }
        client.disconnect()
        link = Link.SignedOut
        problem = ""
    }

    fun connect() {
        val a = account ?: return
        reconnect?.cancel()
        problem = ""
        link = Link.Connecting
        client.login(a.user, a.password)
    }

    override fun online() { main.post {
        val a = account ?: return@post
        attempts = 0
        link = Link.Online
        vault.save(a)
        joined.toList().forEach { client.join(it) }
        note("Connected to Soulseek")
        pump()
    } }

    override fun refused(why: String) { main.post {
        account = null
        vault.clear()
        link = Link.SignedOut
        problem = why
        note("Login refused: $why")
    } }

    override fun offline(why: String, retry: Boolean) { main.post {
        note(why)
        if (account == null) return@post
        link = Link.Offline
        problem = why
        // A file already flowing comes straight from its source, so it doesn't need the server.
        for (i in items.indices) if (items[i].status == Status.Asking || items[i].status == Status.Queued) items[i] = items[i].copy(status = Status.Waiting, speed = 0)
        store()
        if (!retry) return@post
        attempts++
        reconnect = scope.launch {
            // Gentle on the server: 5 s, 20 s, 80 s, then every 5 minutes.
            delay(minOf(300_000L, 5_000L shl (2 * minOf(attempts - 1, 4))))
            connect()
        }
    } }

    // Search.

    fun find(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        search?.let { if (!it.wish) { client.stopSearch(it.token); searches.remove(it.token) } }
        search = Search(-1, q, false)
        prefs.remember(q)
        if (link != Link.Online) {
            search?.running = false
            notice = "Not connected to Soulseek."
        } else client.search(q)
    }

    override fun searchStarted(token: Int, query: String, wish: Boolean) { main.post {
        val s = Search(token, query, wish)
        searches[token] = s
        if (wish) {
            wishHits[query]?.let { old -> searches.remove(old.token); client.stopSearch(old.token) }
            wishHits[query] = s
        } else search = s
        scope.launch { delay(25_000); s.running = false }
    } }

    override fun results(token: Int, offered: Int, tracks: List<Track>) { main.post {
        val s = searches[token] ?: return@post
        s.offered += offered
        if (tracks.isEmpty() || s.tracks.size >= 5_000) return@post
        s.tracks.addAll(tracks)
        s.version++
    } }

    fun addWish(q: String) {
        val w = q.trim()
        if (w.isEmpty() || w in prefs.wishes) return
        prefs.wishes = prefs.wishes + w
        client.wish(w, true)
    }

    fun removeWish(w: String) {
        prefs.wishes = prefs.wishes - w
        wishHits.remove(w)?.let { searches.remove(it.token); client.stopSearch(it.token) }
        client.wish(w, false)
    }

    // Downloads.

    fun part(id: Int) = File(parts, "$id.part")
    private fun at(id: Int) = items.indexOfFirst { it.id == id }
    private inline fun change(id: Int, f: (Item) -> Item) { val i = at(id); if (i >= 0) items[i] = f(items[i]) }

    fun itemFor(t: Track): Item? {
        val raw = Base64.encodeToString(t.raw, Base64.NO_WRAP)
        return items.find { it.raw == raw && it.user == t.user }
    }

    fun request(t: Track) {
        itemFor(t)?.let { old ->
            if (old.status == Status.Failed || old.status == Status.Paused) { resume(old); return }
            if (old.status != Status.Done) { notice = "Already in your downloads."; return }
        }
        val tree = prefs.destination
        scope.launch {
            val hit = withContext(Dispatchers.IO) {
                if (!storage.available(tree)) return@withContext Result.failure(IOException())
                runCatching { storage.find(tree, storage.clean(t.name)) }
            }
            if (hit.isFailure) { notice = "Destination unavailable. Choose the download folder again in Settings."; return@launch }
            val old = hit.getOrNull()
            when {
                old == null -> add(t, false)
                prefs.duplicate == Duplicate.Ask -> clash = Clash(t, old)
                prefs.duplicate == Duplicate.Skip -> notice = "Skipped. You already have ${old.name}."
                else -> add(t, prefs.duplicate == Duplicate.Replace)
            }
        }
    }

    fun add(t: Track, replace: Boolean) {
        val id = prefs.nextId
        prefs.nextId = id + 1
        itemFor(t)?.let { items.remove(it) }
        part(id).delete()
        items.add(Item(id, t.user, Base64.encodeToString(t.raw, Base64.NO_WRAP), storage.clean(t.name), t.label, t.format, t.size, tree = prefs.destination, replace = replace))
        notice = "Added to downloads"
        store()
        pump()
    }

    fun metered() = context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    /** Asks sources for waiting files, up to the chosen number at once. */
    fun pump() {
        if (link == Link.Online && !(prefs.wifiOnly && metered())) {
            var free = prefs.parallel - items.count { it.busy }
            for (i in items.indices) {
                if (free <= 0) break
                val it = items[i]
                if (it.status != Status.Waiting) continue
                free--
                val have = part(it.id).length()
                items[i] = it.copy(status = Status.Asking, got = have, why = "")
                client.download(it.id, it.user, Base64.decode(it.raw, Base64.NO_WRAP), it.size, have)
            }
        }
        DownloadService.sync(context, items)
    }

    fun pause(it: Item) {
        change(it.id) { x -> x.copy(status = Status.Paused, speed = 0) }
        client.cancel(it.id) { main.post { change(it.id) { x -> if (x.status == Status.Paused) x.copy(got = part(x.id).length()) else x }; store() } }
        pump()
    }

    fun resume(it: Item) {
        // Wait for the network thread to let go of the file, so the resume point is final.
        client.cancel(it.id) { main.post {
            change(it.id) { x -> x.copy(status = Status.Waiting, why = "", got = part(x.id).length()) }
            store()
            pump()
        } }
    }

    fun remove(it: Item) {
        items.removeAll { x -> x.id == it.id }
        client.cancel(it.id) { part(it.id).delete() }
        store()
        pump()
    }

    fun clearDone() { items.removeAll { it.status == Status.Done }; store() }

    fun deleteFile(it: Item) {
        scope.launch {
            val ok = withContext(Dispatchers.IO) { storage.delete(Uri.parse(it.uri)) }
            notice = if (ok) "Deleted ${it.name}" else "Couldn't delete the file. It may already be gone."
            if (ok) remove(it)
        }
    }

    override fun partial(download: Int): FileChannel = FileChannel.open(part(download).toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)

    override fun download(id: Int, state: Int, why: String) { main.post {
        when (state) {
            Host.ASKING -> Unit
            Host.QUEUED -> change(id) { if (it.busy) it.copy(status = Status.Queued) else it }
            Host.ACTIVE -> { rates.remove(id); change(id) { if (it.busy) it.copy(status = Status.Active, place = 0) else it } }
            Host.DONE -> { change(id) { it.copy(status = Status.Saving, got = it.size, speed = 0) }; finish(id) }
            Host.FAILED -> {
                // Losing the server isn't the source's fault: try again once back online.
                val wait = link != Link.Online || why.startsWith("Disconnected") || why.startsWith("Not connected")
                change(id) {
                    if (!it.busy) it
                    else it.copy(status = if (wait) Status.Waiting else Status.Failed, why = if (wait) "" else why, speed = 0, got = part(id).length())
                }
                if (!wait) note("Download failed: $why")
            }
        }
        store()
        pump()
    } }

    private fun finish(id: Int) {
        val it = items.getOrNull(at(id)) ?: return
        scope.launch {
            val f = part(id)
            val done = withContext(Dispatchers.IO) {
                runCatching {
                    if (!genuine(f, it.format)) { f.delete(); throw IOException("This file isn't really ${FORMATS[it.format]}, so it was deleted.") }
                    if (!storage.available(it.tree)) throw IOException("Destination unavailable. Choose the folder again, then retry.")
                    storage.save(it.tree, f, it.name, it.format, it.replace).also { f.delete() }
                }
            }
            done.onSuccess { uri -> change(id) { x -> x.copy(status = Status.Done, uri = uri.toString()) } }
            done.onFailure { e ->
                val why = if (e is IOException) e.message ?: "Couldn't save the file." else "Couldn't save the file."
                change(id) { x -> x.copy(status = Status.Failed, why = why) }
                note("Saving failed: ${e.javaClass.simpleName}")
            }
            store()
            pump()
        }
    }

    private fun genuine(f: File, format: Int): Boolean = f.inputStream().use { s ->
        val start = s.readNBytes(10)
        // A FLAC can sit behind an ID3 tag as large as its artwork, so read past the tag.
        var tag = 0
        if (start.size == 10 && String(start, 0, 3, Charsets.ISO_8859_1) == "ID3") for (i in 6..9) tag = tag * 128 + (start[i].toInt() and 127)
        Core.signature(format, start + s.readNBytes(minOf(tag, 32 shl 20) + 64))
    }

    override fun place(id: Int, position: Int) { main.post { change(id) { it.copy(place = position, status = if (it.status == Status.Asking) Status.Queued else it.status) } } }

    override fun progress(id: Int, bytes: Long) { main.post {
        val now = System.nanoTime()
        val (t0, b0) = rates.getOrPut(id) { now to bytes }
        change(id) {
            val dt = (now - t0) / 1e9
            // Smoothed over a couple of seconds so the number is readable.
            if (dt < 0.9) it.copy(got = bytes) else {
                rates[id] = now to bytes
                val v = ((bytes - b0) / dt).toLong()
                it.copy(got = bytes, speed = if (it.speed == 0L) v else (it.speed * 6 + v * 4) / 10)
            }
        }
    } }

    // Sharing.

    fun shareFolder(tree: String) { prefs.shareFolder = tree; rescan() }

    fun rescan() {
        val tree = prefs.shareFolder
        scanning = true
        scope.launch {
            val found = withContext(Dispatchers.IO) { if (tree.isEmpty()) emptyMap() else runCatching { storage.scan(tree) }.getOrDefault(emptyMap()) }
            shared = found
            sharedCount = found.size
            scanning = false
            client.share(found.mapValues { it.value.size })
        }
    }

    override fun shared(path: String): FileChannel {
        val f = shared[path] ?: throw IOException("not shared")
        val fd = context.contentResolver.openFileDescriptor(f.uri, "r") ?: throw IOException("can't open")
        return android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).channel
    }

    override fun uploading(user: String, path: String) { main.post { note("Sending ${path.substringAfterLast('\\')} to $user") } }

    // Chat.

    fun join(room: String) { if (room !in joined) { joined.add(room); client.join(room) } }
    fun leave(room: String) { joined.remove(room); chats.remove(room); client.leave(room) }

    fun say(chat: String, text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        if (link != Link.Online) { notice = "Not connected to Soulseek."; return }
        // The server echoes room messages but not private ones.
        if (chat.startsWith("@")) { client.message(chat.drop(1), t); hear(chat, Line(user, t, true)) } else client.say(chat, t)
    }

    private fun hear(chat: String, l: Line) { chats[chat] = ((chats[chat] ?: emptyList()) + l).takeLast(300) }

    override fun privateMessage(user: String, text: String, at: Long) { main.post { hear("@$user", Line(user, text, false)) } }
    override fun roomMessage(room: String, user: String, text: String) { main.post { if (room in joined) hear(room, Line(user, text, user == this.user)) } }
    override fun rooms(names: List<String>, users: List<Int>) { main.post { rooms.clear(); rooms.addAll(names.zip(users)) } }

    // Messages and diagnostics.

    override fun notice(text: String) { main.post { notice = text; note(text) } }
    override fun log(line: String) { main.post { note(line) } }

    private fun note(line: String) {
        logs.add("${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())}  $line")
        if (logs.size > 500) logs.removeRange(0, 100)
    }

    // Saved queue.

    private fun store() {
        val a = JSONArray()
        for (it in items) a.put(JSONObject().apply {
            put("id", it.id); put("user", it.user); put("raw", it.raw); put("name", it.name); put("label", it.label)
            put("format", it.format); put("size", it.size); put("status", it.status.name); put("why", it.why)
            put("uri", it.uri); put("tree", it.tree); put("replace", it.replace)
        })
        val text = a.toString()
        scope.launch(SAVER) {
            val tmp = File(ledger.path + ".tmp")
            tmp.writeText(text)
            tmp.renameTo(ledger)
        }
    }

    private fun load() {
        val a = try { JSONArray(ledger.readText()) } catch (e: IOException) { return } catch (e: org.json.JSONException) { return }
        for (i in 0 until a.length()) a.getJSONObject(i).run {
            val was = Status.entries.find { it.name == getString("status") } ?: Status.Waiting
            val id = getInt("id")
            val status = if (was == Status.Asking || was == Status.Queued || was == Status.Active || was == Status.Saving) Status.Waiting else was
            items.add(Item(id, getString("user"), getString("raw"), getString("name"), getString("label"), getInt("format"), getLong("size"), status,
                if (was == Status.Done) getLong("size") else part(id).length(), why = getString("why"), uri = getString("uri"), tree = getString("tree"), replace = getBoolean("replace")))
        }
    }

    companion object {
        val FORMATS = listOf("MP3", "FLAC", "AIFF")
        /** One at a time, so an older queue can't overwrite a newer one. */
        private val SAVER = Dispatchers.IO.limitedParallelism(1)
    }
}
