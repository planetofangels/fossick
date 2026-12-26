package lolz.planetofangels.fossick

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Base64
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import org.torproject.jni.TorService
import java.security.SecureRandom
import kotlin.concurrent.thread

// The app's own Tor. There is no direct rule, so without Tor a page fails instead of using the normal connection.
object Tor {
    private const val START_LIMIT_MS = 75_000L
    private const val IDLE_MS = 5 * 60_000L
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var service: TorService? = null
    private var bound = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) { service = (binder as TorService.LocalBinder).service }
        override fun onServiceDisconnected(name: ComponentName) { service = null }
    }
    private lateinit var app: Context
    private val stop = Runnable {
        if (bound) runCatching { app.unbindService(connection) }
        bound = false
        service = null
    }

    fun start(context: Context) {
        app = context.applicationContext
        main.removeCallbacks(stop)
        if (!bound) bound = runCatching { app.bindService(Intent(app, TorService::class.java), connection, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
    }

    fun stopLater() {
        main.removeCallbacks(stop)
        if (bound) main.postDelayed(stop, IDLE_MS)
    }

    fun route(context: Context, tor: Boolean, done: (Boolean) -> Unit) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return done(!tor)
        if (!tor) return ProxyController.getInstance().clearProxyOverride(main::post) { done(true) }
        start(context)
        thread {
            val port = waitForPort()
            main.post {
                if (port <= 0) return@post done(false)
                val config = ProxyConfig.Builder().addProxyRule("socks5://127.0.0.1:$port").build()
                runCatching { ProxyController.getInstance().setProxyOverride(config, main::post) { done(true) } }.onFailure { done(false) }
            }
        }
    }

    // For the music search, which looks for its own exit. Not for the main thread.
    fun port(context: Context): Int {
        start(context)
        return waitForPort(false)
    }

    private fun waitForPort(oneExit: Boolean = true): Int {
        val until = System.currentTimeMillis() + START_LIMIT_MS
        while (System.currentTimeMillis() < until) {
            val s = service
            if (s != null && runCatching { s.getInfo("status/circuit-established") }.getOrNull()?.trim() == "1") {
                runCatching {
                    if (!oneExit) s.torControlConnection.resetConf(listOf("ExitNodes"))
                    else pickExit(s)?.let { s.torControlConnection.setConf("ExitNodes", "\$$it") }
                    s.torControlConnection.signal("NEWNYM")
                }
                return s.socksPort
            }
            Thread.sleep(300)
        }
        return -1
    }

    // One exit per search: Google drops an upload when the results are requested from another address.
    // Chosen at random by bandwidth, like Tor does itself.
    private fun pickExit(s: TorService): String? {
        val exits = ArrayList<Pair<String, Long>>()
        var id = ""
        var usable = false
        for (line in s.getInfo("ns/all").orEmpty().lineSequence()) when {
            line.startsWith("r ") -> { id = line.split(" ").getOrElse(2) { "" }; usable = false }
            line.startsWith("s ") -> {
                val flags = line.split(" ")
                usable = "Exit" in flags && "BadExit" !in flags && "Running" in flags && "Fast" in flags && "Stable" in flags
            }
            line.startsWith("w ") && usable -> {
                val weight = Regex("Bandwidth=(\\d+)").find(line)?.groupValues?.get(1)?.toLong() ?: 0
                if (weight > 0) exits += id to weight
            }
        }
        if (exits.size < 50) return null
        var at = (SecureRandom().nextDouble() * exits.sumOf { it.second }).toLong()
        val chosen = exits.first { at -= it.second; at < 0 }.first
        return Base64.decode(chosen + "=", Base64.DEFAULT).joinToString("") { "%02X".format(it) }
    }
}
