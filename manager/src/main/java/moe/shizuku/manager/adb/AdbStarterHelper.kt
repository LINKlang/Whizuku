package moe.shizuku.manager.adb

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.lifecycle.Observer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import moe.shizuku.manager.ShizukuSettings
import moe.shizuku.manager.starter.Starter
import rikka.shizuku.Shizuku
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

object AdbStarterHelper {

    private const val TAG = "AdbStarterHelper"
    const val LOCALHOST = "127.0.0.1"
    const val DEFAULT_TCP_PORT = ShizukuSettings.DEFAULT_TCP_PORT

    enum class TcpProbeResult {
        UNREACHABLE,
        AUTHORIZATION_REQUIRED,
        AUTHORIZED
    }

    fun loadKey(): AdbKey {
        return try {
            AdbKey(PreferenceAdbKeyStore(ShizukuSettings.getPreferences()), "shizuku")
        } catch (e: Throwable) {
            throw AdbKeyException(e)
        }
    }

    /**
     * Checks whether a TCP port is accepting connections on [host] (with IPv6 `::1` fallback when host is `127.0.0.1`).
     */
    fun isPortReachable(
        host: String = LOCALHOST,
        port: Int,
        timeoutMs: Int = 400
    ): Boolean {
        if (port !in 1..65535) return false
        if (probeSocket(host, port, timeoutMs)) return true
        if (host == LOCALHOST) {
            return probeSocket("::1", port, timeoutMs)
        }
        return false
    }

    private fun probeSocket(host: String, port: Int, timeoutMs: Int): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        } catch (_: IOException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Executes [block] with an [AdbClient], guaranteeing [AdbClient.close] is called immediately
     * if the enclosing coroutine is cancelled (unblocking socket I/O) or when [block] completes.
     */
    suspend fun <T> withCancellableClient(
        client: AdbClient,
        block: (AdbClient) -> T
    ): T = coroutineScope {
        val finished = AtomicBoolean(false)
        val cancelWatcher = launch {
            try {
                awaitCancellation()
            } finally {
                if (!finished.get()) {
                    client.close()
                }
            }
        }
        try {
            withContext(Dispatchers.IO) {
                client.use { block(it) }
            }
        } finally {
            finished.set(true)
            cancelWatcher.cancel()
        }
    }

    /**
     * Probes local TCP ADB without triggering any authorization prompt (`allowPublicKeyOffer = false`).
     * Cleanly distinguishes:
     *  - [TcpProbeResult.UNREACHABLE]: port not listening
     *  - [TcpProbeResult.AUTHORIZATION_REQUIRED]: port listening, but ADB key not authorized
     *  - [TcpProbeResult.AUTHORIZED]: port listening and ADB authentication succeeded
     */
    suspend fun probeTcpAdb(
        port: Int = ShizukuSettings.getTcpPort(),
        host: String = LOCALHOST
    ): TcpProbeResult = withContext(Dispatchers.IO) {
        if (!isPortReachable(host, port, timeoutMs = 400)) {
            return@withContext TcpProbeResult.UNREACHABLE
        }
        val key = try {
            loadKey()
        } catch (e: AdbKeyException) {
            Log.e(TAG, "Failed to load ADB key during probe", e)
            return@withContext TcpProbeResult.UNREACHABLE
        }

        val client = AdbClient(
            host = host,
            port = port,
            key = key,
            connectTimeoutMs = 2000,
            readTimeoutMs = 3000,
            allowPublicKeyOffer = false
        )
        try {
            withCancellableClient(client) { it.connect() }
            TcpProbeResult.AUTHORIZED
        } catch (e: CancellationException) {
            throw e
        } catch (e: AdbAuthorizationRequiredException) {
            Log.i(TAG, "Local TCP ADB at $host:$port reachable but needs authorization")
            TcpProbeResult.AUTHORIZATION_REQUIRED
        } catch (e: Throwable) {
            Log.d(TAG, "Local TCP ADB probe failed at $host:$port: ${e.javaClass.simpleName}: ${e.message}")
            TcpProbeResult.UNREACHABLE
        }
    }

    /**
     * Waits up to [timeoutMs] for the Shizuku Binder service to respond to [Shizuku.pingBinder].
     */
    suspend fun waitForBinder(
        timeoutMs: Long = 10_000L,
        pollIntervalMs: Long = 400L
    ): Boolean {
        if (Shizuku.pingBinder()) return true
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            delay(pollIntervalMs)
            if (Shizuku.pingBinder()) {
                return true
            }
        }
        return Shizuku.pingBinder()
    }

    /**
     * Discovers the active Wireless ADB TLS connect port via mDNS with a strict timeout.
     * Always stops NsdManager discovery on completion, timeout, or cancellation.
     */
    suspend fun discoverWirelessAdbPort(
        context: Context,
        timeoutMs: Long = 12_000L
    ): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null

        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val resolved = AtomicBoolean(false)
                lateinit var adbMdns: AdbMdns
                val observer = Observer<Int> { port ->
                    if (port > 0 && resolved.compareAndSet(false, true)) {
                        adbMdns.stop()
                        if (cont.isActive) {
                            cont.resume(port)
                        }
                    }
                }
                adbMdns = AdbMdns(context.applicationContext, AdbMdns.TLS_CONNECT, observer)
                cont.invokeOnCancellation {
                    adbMdns.stop()
                }
                adbMdns.start()
            }
        }
    }

    /**
     * Connects to ADB on [host]:[port], runs [Starter.internalCommand], and verifies [Shizuku.pingBinder].
     */
    suspend fun startServerViaAdb(
        host: String = LOCALHOST,
        port: Int,
        allowPublicKeyOffer: Boolean = true,
        onAuthorizationRequired: (() -> Unit)? = null,
        outputListener: ((String) -> Unit)? = null
    ): Result<Unit> {
        Log.i(TAG, "Starting Shizuku via ADB on $host:$port (allowPublicKeyOffer=$allowPublicKeyOffer)")
        val key = try {
            loadKey()
        } catch (e: AdbKeyException) {
            return Result.failure(e)
        }

        return try {
            val client = AdbClient(
                host = host,
                port = port,
                key = key,
                allowPublicKeyOffer = allowPublicKeyOffer,
                onAuthorizationRequired = onAuthorizationRequired
            )
            withCancellableClient(client) { adb ->
                adb.connect()
                Log.d(TAG, "Connected to ADB at $host:$port, executing starter command")
                adb.shellCommand(Starter.internalCommand) { bytes ->
                    val chunk = String(bytes, Charsets.UTF_8)
                    Log.v(TAG, "Starter output: $chunk")
                    outputListener?.invoke(chunk)
                }
            }

            if (waitForBinder(timeoutMs = 10_000L, pollIntervalMs = 400L)) {
                Log.i(TAG, "Shizuku binder confirmed alive after ADB start on $host:$port")
                Result.success(Unit)
            } else {
                Log.w(TAG, "Starter command completed on $host:$port but Shizuku binder did not appear")
                Result.failure(AdbServiceUnavailableException("Shizuku service did not respond after starter command"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "ADB start failed on $host:$port: ${e.javaClass.simpleName}: ${e.message}")
            Result.failure(e)
        }
    }

    /**
     * Attempts to start the Shizuku server via ADB on the specified port.
     * Kept for backward compatibility with existing callers.
     */
    suspend fun start(host: String = LOCALHOST, port: Int): Boolean {
        return startServerViaAdb(host = host, port = port, allowPublicKeyOffer = false).isSuccess
    }
}
