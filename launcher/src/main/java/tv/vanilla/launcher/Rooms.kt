package tv.vanilla.launcher

import android.content.Context
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.compose.runtime.mutableStateOf
import org.json.JSONObject
import java.net.ServerSocket
import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.concurrent.thread

/** Another Vanilla box on the network and what it's watching ("" = nothing in Live TV). */
data class Peer(
    val name: String, val host: String, val port: Int, val playing: String = "", val logo: String = "", val service: String = name,
    /** Screen off (Android standby). It still answers and wakes up when sent a channel. */
    val asleep: Boolean = false,
    /** Didn't answer the last check (unplugged, off Wi-Fi). */
    val offline: Boolean = false,
) {
    val status get() = when { offline -> "Offline"; asleep -> "Asleep"; playing.isNotBlank() -> playing; else -> "Not watching" }
}

/** [p]'s name, with the end of its address added when another TV has the same name. */
fun roomLabel(p: Peer, all: List<Peer>) = if (all.count { it.name.equals(p.name, true) } > 1) "${p.name} (.${p.host.substringAfterLast('.')})" else p.name

private const val SERVICE = "_vanillahome._tcp."
private const val PORT = 8766

/** What Live TV on this box is playing right now, or null. */
fun readPlaying(ctx: Context): JSONObject? = runCatching {
    val text = ctx.contentResolver.query(Uri.parse("content://tv.vanilla.live.glance/playing"), null, null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    } ?: return null
    JSONObject(text).takeIf { it.optString("name").isNotBlank() && System.currentTimeMillis() - it.optLong("at") < 12 * 3600_000L }
}.getOrNull()

/**
 * Rooms: each box announces itself on the local network (mDNS) and answers on port 8766:
 * `GET /now` (its name, what it's watching, whether it's asleep, and the other TVs it knows) and
 * `GET /tune?ch=<channel name>&in=<ms>` (wake up and open that channel in Live TV, starting playback `in` ms from now
 * so several TVs can start together).
 *
 * Sleeping boxes stop announcing themselves but still answer, so every TV ever seen (or listed by the setup app) is
 * remembered and checked directly. A private TV doesn't announce itself, refuses /tune and /home, and is dropped by
 * the others.
 */
class Rooms private constructor(private val ctx: Context) {
    companion object {
        @Volatile private var instance: Rooms? = null
        /** One per process, so the always-on Home button service can answer other TVs even while Home isn't showing. */
        fun get(ctx: Context): Rooms = instance ?: synchronized(this) { instance ?: Rooms(ctx.applicationContext).also { instance = it } }
    }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    val peers = mutableStateOf<List<Peer>>(emptyList())
    /** Read fresh each time, so renaming the TV in Android settings shows up without a restart. */
    val myName: String get() = runCatching { android.provider.Settings.Global.getString(ctx.contentResolver, "device_name") }.getOrNull()?.ifBlank { null } ?: Build.MODEL
    private var announced: String? = null
    private var regListener: NsdManager.RegistrationListener? = null
    private val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
    private var server: ServerSocket? = null
    private var registered: String? = null
    private val pending = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var started = false
    private val prefs = ctx.getSharedPreferences("rooms", Context.MODE_PRIVATE)
    private val launcherPrefs = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    /** Hidden from other TVs: not announced, and they can't send it channels or copy its Home. */
    var private: Boolean
        get() = launcherPrefs.getBoolean("rooms_private", false)
        set(on) {
            launcherPrefs.edit().putBoolean("rooms_private", on).apply()
            announced = null
            if (on) { regListener?.let { l -> runCatching { nsd.unregisterService(l) } }; regListener = null; registered = null } else announce()
        }

    /** Every other TV seen so far, host to name, so sleeping TVs (which stop announcing) stay listed. */
    private fun known(): Map<String, String> = runCatching {
        val j = JSONObject(prefs.getString("known", "{}") ?: "{}"); j.keys().asSequence().associateWith { j.optString(it) }
    }.getOrDefault(emptyMap())

    private fun remember(host: String, name: String = "") {
        if (host.isBlank() || host in myHosts()) return
        val k = known()
        if (k[host] == name || (name.isBlank() && host in k)) return
        prefs.edit().putString("known", JSONObject(k + (host to name.ifBlank { k[host].orEmpty() })).toString()).apply()
    }

    private fun forget(host: String) {
        prefs.edit().putString("known", JSONObject(known() - host).toString()).apply()
        peers.value = peers.value.filter { it.host != host }
    }

    /** Adds the setup app's list of boxes (addresses, optionally with an adb port). */
    fun seed(hosts: List<String>) = hosts.map { it.substringBefore(':').trim() }.filter { it.isNotBlank() }.distinct().forEach { remember(it) }

    private fun myHosts(): Set<String> = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }.mapNotNull { it.hostAddress }.toSet()
    }.getOrDefault(emptySet())

    private fun asleep() = !(ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive

    /** Turns the screen (and over HDMI-CEC, the TV) on before a channel is sent here. */
    @Suppress("DEPRECATION")
    private fun wake() = runCatching {
        if (!asleep()) return@runCatching
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        pm.newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "vanilla:rooms")
            .acquire(10_000L)
    }

    @Synchronized
    fun start() {
        if (started) return
        started = true
        thread(isDaemon = true, name = "rooms") { serve() }
        announce()
        runCatching { nsd.discoverServices(SERVICE, NsdManager.PROTOCOL_DNS_SD, discListener) }
    }

    /** (Re-)registers this box under its current name. */
    private fun announce() {
        if (private) return
        val name = myName
        if (name == announced) return
        regListener?.let { l -> runCatching { nsd.unregisterService(l) } }
        announced = name
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) { registered = info.serviceName }
            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) = Unit
        }
        regListener = l
        runCatching { nsd.registerService(NsdServiceInfo().apply { serviceName = name; serviceType = SERVICE; port = PORT }, NsdManager.PROTOCOL_DNS_SD, l) }
    }

    private fun serve() = runCatching {
        val s = ServerSocket(PORT).also { server = it }
        while (true) {
            val sock = s.accept()
            thread(isDaemon = true) {
                runCatching {
                    sock.soTimeout = 4000
                    val line = sock.getInputStream().bufferedReader().readLine().orEmpty()
                    val path = line.split(' ').getOrNull(1).orEmpty()
                    val from = sock.inetAddress?.hostAddress.orEmpty()
                    val body = when {
                        private -> """{"private":true}"""
                        path.startsWith("/now") -> {
                            // Only other Vanilla TVs say tv=1; the setup app and browsers aren't remembered.
                            if ("tv=1" in path && from.isNotBlank() && !from.startsWith("127.")) remember(from)
                            val p = readPlaying(ctx)
                            JSONObject().put("name", myName).put("playing", p?.optString("name") ?: "").put("logo", p?.optString("logo") ?: "")
                                .put("asleep", asleep()).put("tvs", org.json.JSONArray(known().filterValues { it.isNotBlank() }.keys.toList())).toString()
                        }
                        path.startsWith("/home") -> homeSnapshot(ctx).toString()
                        path.startsWith("/tune?") -> {
                            val q = path.substringAfter('?').split('&').associate { kv -> kv.substringBefore('=') to URLDecoder.decode(kv.substringAfter('=', ""), "UTF-8") }
                            val ch = q["ch"].orEmpty()
                            val startIn = q["in"]?.toLongOrNull() ?: 0L
                            if (ch.isNotBlank()) { wake(); main.post { openLive(ctx, "tune", ch, startIn) } }
                            """{"ok":true}"""
                        }
                        else -> """{"error":"not found"}"""
                    }
                    val bytes = body.toByteArray()
                    sock.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(bytes); flush()
                    }
                }
                runCatching { sock.close() }
            }
        }
    }

    /** Refreshes every known TV: name, what it's watching, asleep or offline. Call off the main thread. */
    fun poll() {
        announce()
        if (private) { peers.value = emptyList(); return }
        val now = peers.value.associateBy { it.host }
        val hosts = (known().keys + now.keys).filter { it !in myHosts() }.distinct()
        val next = hosts.mapNotNull { host ->
            val old = now[host] ?: Peer(known()[host].orEmpty().ifBlank { host }, host, PORT)
            val j = runCatching { JSONObject(httpGet("http://$host:${old.port}/now?tv=1", 3000)) }.getOrNull()
                // Addresses that never answered (e.g. a setup-app entry that isn't a Vanilla TV) stay hidden.
                ?: return@mapNotNull if (known()[host].isNullOrBlank() && host !in now) null else old.copy(offline = true)
            if (j.optBoolean("private")) { forget(host); return@mapNotNull null }
            val name = j.optString("name").ifBlank { old.name }
            remember(host, name)
            j.optJSONArray("tvs")?.let { a -> (0 until a.length()).forEach { remember(a.optString(it)) } }
            old.copy(name = name, playing = j.optString("playing"), logo = j.optString("logo"), asleep = j.optBoolean("asleep"), offline = false)
        }
        peers.value = next
    }

    /** Tunes [channel] on each of [to] at once, all starting playback [startIn] ms from now. */
    fun send(to: List<Peer>, channel: String, startIn: Long = 0L) = to.forEach { p ->
        thread(isDaemon = true) {
            runCatching { httpGet("http://${p.host}:${p.port}/tune?ch=" + URLEncoder.encode(channel, "UTF-8") + "&in=$startIn", 4000) }
        }
    }

    private val discListener = object : NsdManager.DiscoveryListener {
        override fun onServiceFound(info: NsdServiceInfo) {
            if (info.serviceName == (registered ?: announced)) return
            synchronized(pending) { pending.addLast(info) }
            resolveNext()
        }
        // A TV going to sleep stops announcing itself; poll() keeps it listed and marks it asleep or offline.
        override fun onServiceLost(info: NsdServiceInfo) = Unit
        override fun onDiscoveryStarted(type: String) = Unit
        override fun onDiscoveryStopped(type: String) = Unit
        override fun onStartDiscoveryFailed(type: String, code: Int) = Unit
        override fun onStopDiscoveryFailed(type: String, code: Int) = Unit
    }

    // NsdManager resolves one service at a time.
    private fun resolveNext() {
        val next = synchronized(pending) { if (resolving) null else pending.removeFirstOrNull()?.also { resolving = true } } ?: return
        @Suppress("DEPRECATION")
        nsd.resolveService(next, object : NsdManager.ResolveListener {
            override fun onServiceResolved(info: NsdServiceInfo) {
                val host = info.host?.hostAddress
                if (host != null && info.serviceName != registered && host !in myHosts()) {
                    remember(host, info.serviceName)
                    peers.value = peers.value.filter { it.service != info.serviceName && it.host != host } + Peer(info.serviceName, host, info.port)
                }
                synchronized(pending) { resolving = false }; resolveNext()
            }
            override fun onResolveFailed(info: NsdServiceInfo, code: Int) { synchronized(pending) { resolving = false }; resolveNext() }
        })
    }
}
