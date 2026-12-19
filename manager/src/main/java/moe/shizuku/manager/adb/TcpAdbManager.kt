package moe.shizuku.manager.adb

import android.Manifest.permission.WRITE_SECURE_SETTINGS
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import moe.shizuku.manager.ShizukuSettings
import moe.shizuku.manager.ShizukuSettings.LaunchMethod
import rikka.shizuku.Shizuku
import java.io.EOFException
import java.net.ConnectException
import java.net.SocketException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLProtocolException

enum class TcpAdbStatus {
    DISABLED,
    WAITING_FOR_PAIRING,
    SWITCHING_TO_TCP,
    CONNECTING_LOCAL_ADB,
    ENABLED,
    ADB_UNAVAILABLE,
    AUTHORIZATION_REQUIRED,
    DISABLING
}

data class TcpAdbUiState(
    val enabled: Boolean = false,
    val status: TcpAdbStatus = TcpAdbStatus.DISABLED,
    val tcpPort: Int = ShizukuSettings.DEFAULT_TCP_PORT,
    val tcpPortReachable: Boolean = false,
    val adbAuthenticated: Boolean = false,
    val serviceRunning: Boolean = false,
    val isBusy: Boolean = false
)

enum class DisableFailureReason {
    AUTHORIZATION_REQUIRED,
    USB_REQUEST_FAILED,
    PORT_STILL_OPEN
}

sealed class DisableTcpResult {
    data object Success : DisableTcpResult()
    data object AlreadyClosed : DisableTcpResult()
    data class Failed(val reason: DisableFailureReason) : DisableTcpResult()
}

/**
 * Coordinates TCP ADB Persistent Mode (`tcpip:5555` / `usb:`) and bounded local TCP recovery.
 *
 * All enable, disable, and recovery flows are serialized via [operationMutex] to prevent
 * duplicate server launches, stacked ADB authorization dialogs, and socket leaks.
 */
object TcpAdbManager {

    private const val TAG = "TcpAdbManager"

    private const val AUTO_RECOVERY_WINDOW_MS = 60_000L
    private const val MAX_AUTO_RECOVERIES_PER_WINDOW = 2
    private const val MIN_AUTO_RECOVERY_INTERVAL_MS = 5_000L
    private const val BINDER_DEAD_SETTLE_DELAY_MS = 1_500L

    private const val TCP_WAIT_INITIAL_DELAY_MS = 600L
    private const val TCP_WAIT_MAX_ATTEMPTS = 12
    private const val CONNECT_AFTER_SWITCH_ATTEMPTS = 3
    private const val DISABLE_VERIFY_ATTEMPTS = 8
    private const val DISABLE_VERIFY_INTERVAL_MS = 500L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val operationMutex = Mutex()
    private val recoveryLock = Any()

    @Volatile
    private var activeJob: Job? = null

    @Volatile
    private var autoRecoveryWindowStartMs: Long = 0L

    @Volatile
    private var autoRecoveryAttemptsInWindow: Int = 0

    @Volatile
    private var lastAutoRecoveryAttemptMs: Long = 0L

    private val _uiState = MutableStateFlow(TcpAdbUiState())
    val uiState: StateFlow<TcpAdbUiState> = _uiState.asStateFlow()

    fun initialize() {
        val enabled = ShizukuSettings.isTcpModeEnabled()
        val port = ShizukuSettings.getTcpPort()
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        _uiState.value = TcpAdbUiState(
            enabled = enabled,
            status = if (enabled) {
                if (running) TcpAdbStatus.ENABLED else TcpAdbStatus.CONNECTING_LOCAL_ADB
            } else {
                TcpAdbStatus.DISABLED
            },
            tcpPort = port,
            serviceRunning = running
        )
    }

    fun onBinderReceived() {
        synchronized(recoveryLock) {
            autoRecoveryAttemptsInWindow = 0
            autoRecoveryWindowStartMs = 0L
        }
        ShizukuSettings.setUserStopped(false)
        _uiState.update { current ->
            current.copy(
                serviceRunning = true,
                status = if (current.enabled && current.adbAuthenticated && !current.isBusy) {
                    TcpAdbStatus.ENABLED
                } else {
                    current.status
                }
            )
        }
    }

    /**
     * Must be invoked before calling [Shizuku.exit] on explicit user stop so binder death
     * listeners do not immediately auto-restart the service.
     */
    fun onUserStoppedService() {
        Log.i(TAG, "User explicitly stopped Whizuku service; suppressing auto-recovery")
        ShizukuSettings.setUserStopped(true)
        cancelActiveOperation()
        _uiState.update { it.copy(serviceRunning = false, isBusy = false) }
    }

    fun onManualStartInitiated() {
        ShizukuSettings.setUserStopped(false)
        synchronized(recoveryLock) {
            autoRecoveryAttemptsInWindow = 0
        }
    }

    fun onBinderDead(context: Context) {
        _uiState.update { it.copy(serviceRunning = false) }

        if (!ShizukuSettings.isTcpModeEnabled()) return
        if (ShizukuSettings.isUserStopped()) {
            Log.d(TAG, "Binder dead ignored because user explicitly stopped the service")
            return
        }
        if (operationMutex.isLocked) {
            Log.d(TAG, "Binder dead ignored because a TCP ADB operation is already running")
            return
        }
        if (!reserveAutoRecoverySlot()) {
            Log.w(TAG, "Binder dead auto-recovery skipped due to rate limit/backoff")
            return
        }

        val appContext = context.applicationContext
        launchTracked {
            delay(BINDER_DEAD_SETTLE_DELAY_MS)
            if (!ShizukuSettings.isTcpModeEnabled() || ShizukuSettings.isUserStopped() || Shizuku.pingBinder()) {
                return@launchTracked
            }
            Log.i(TAG, "Binder died unexpectedly; attempting bounded local TCP ADB recovery")
            recoverLocalTcpOnly(appContext, allowPublicKeyOffer = false)
        }
    }

    /**
     * Called when Whizuku UI is opened while the service is not running.
     * Prioritizes local TCP ADB (`127.0.0.1:<port>`) without touching Wi-Fi or mDNS.
     */
    fun tryRecoverOnAppOpen(context: Context) {
        if (!ShizukuSettings.isTcpModeEnabled()) return
        if (ShizukuSettings.isUserStopped()) {
            Log.d(TAG, "App-open TCP recovery skipped because user explicitly stopped service")
            return
        }
        if (Shizuku.pingBinder()) {
            onBinderReceived()
            return
        }
        if (operationMutex.isLocked) return
        if (!reserveAutoRecoverySlot()) {
            Log.d(TAG, "App-open TCP recovery skipped due to cooldown/backoff")
            return
        }

        val appContext = context.applicationContext
        launchTracked {
            recoverLocalTcpOnly(appContext, allowPublicKeyOffer = false)
        }
    }

    /**
     * Non-intrusive status refresh for UI screens. Never switches `adbd`, never starts mDNS,
     * and never triggers ADB authorization dialogs.
     */
    fun refreshStatus() {
        val enabled = ShizukuSettings.isTcpModeEnabled()
        val tcpPort = ShizukuSettings.getTcpPort()
        if (!enabled) {
            val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
            _uiState.update {
                it.copy(
                    enabled = false,
                    status = TcpAdbStatus.DISABLED,
                    tcpPort = tcpPort,
                    serviceRunning = running,
                    isBusy = false
                )
            }
            return
        }

        if (operationMutex.isLocked) return

        scope.launch {
            if (!operationMutex.tryLock()) return@launch
            try {
                val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
                when (AdbStarterHelper.probeTcpAdb(port = tcpPort)) {
                    AdbStarterHelper.TcpProbeResult.AUTHORIZED -> {
                        _uiState.value = TcpAdbUiState(
                            enabled = true,
                            status = TcpAdbStatus.ENABLED,
                            tcpPort = tcpPort,
                            tcpPortReachable = true,
                            adbAuthenticated = true,
                            serviceRunning = running,
                            isBusy = false
                        )
                    }
                    AdbStarterHelper.TcpProbeResult.AUTHORIZATION_REQUIRED -> {
                        _uiState.value = TcpAdbUiState(
                            enabled = true,
                            status = TcpAdbStatus.AUTHORIZATION_REQUIRED,
                            tcpPort = tcpPort,
                            tcpPortReachable = true,
                            adbAuthenticated = false,
                            serviceRunning = running,
                            isBusy = false
                        )
                    }
                    AdbStarterHelper.TcpProbeResult.UNREACHABLE -> {
                        val status = if (!ShizukuSettings.hasStoredAdbKey()) {
                            TcpAdbStatus.WAITING_FOR_PAIRING
                        } else {
                            TcpAdbStatus.ADB_UNAVAILABLE
                        }
                        _uiState.value = TcpAdbUiState(
                            enabled = true,
                            status = status,
                            tcpPort = tcpPort,
                            tcpPortReachable = false,
                            adbAuthenticated = false,
                            serviceRunning = running,
                            isBusy = false
                        )
                    }
                }
            } finally {
                operationMutex.unlock()
            }
        }
    }

    /**
     * Full user-initiated enable/setup flow:
     * 1. Probe `127.0.0.1:<port>` first (never re-switch `adbd` if already listening).
     * 2. If unreachable, discover Wireless ADB TLS port via mDNS.
     * 3. Connect with saved [AdbKey] and send ADB protocol service request `tcpip:<port>`.
     * 4. Handle expected `adbd` restart disconnect and wait with finite retries + backoff.
     * 5. Connect to `127.0.0.1:<port>` with the same key, run `Starter.internalCommand`, and
     *    verify `Shizuku.pingBinder()`.
     */
    suspend fun enableTcpMode(context: Context): Boolean {
        val appContext = context.applicationContext
        cancelActiveOperation()
        ShizukuSettings.setUserStopped(false)
        ShizukuSettings.setTcpModeEnabled(true)
        synchronized(recoveryLock) {
            autoRecoveryAttemptsInWindow = 0
        }

        val tcpPort = ShizukuSettings.getTcpPort()

        return operationMutex.withLock {
            try {
                _uiState.value = TcpAdbUiState(
                    enabled = true,
                    status = TcpAdbStatus.CONNECTING_LOCAL_ADB,
                    tcpPort = tcpPort,
                    serviceRunning = runCatching { Shizuku.pingBinder() }.getOrDefault(false),
                    isBusy = true
                )

                // Step 1: Check whether 127.0.0.1:<port> is already listening & authorized
                when (AdbStarterHelper.probeTcpAdb(port = tcpPort)) {
                    AdbStarterHelper.TcpProbeResult.AUTHORIZED -> {
                        Log.i(TAG, "Local TCP ADB on port $tcpPort is already authorized; skipping tcpip switch")
                        if (Shizuku.pingBinder()) {
                            ShizukuSettings.setLastLaunchMode(LaunchMethod.ADB)
                            _uiState.value = TcpAdbUiState(
                                enabled = true,
                                status = TcpAdbStatus.ENABLED,
                                tcpPort = tcpPort,
                                tcpPortReachable = true,
                                adbAuthenticated = true,
                                serviceRunning = true,
                                isBusy = false
                            )
                            return@withLock true
                        }
                        return@withLock connectLocalAndStartServer(tcpPort, maxAttempts = 2)
                    }

                    AdbStarterHelper.TcpProbeResult.AUTHORIZATION_REQUIRED -> {
                        Log.i(TAG, "Local TCP ADB on port $tcpPort is reachable but requires authorization")
                        return@withLock connectLocalAndStartServer(tcpPort, maxAttempts = 1)
                    }

                    AdbStarterHelper.TcpProbeResult.UNREACHABLE -> {
                        // Proceed to Wireless ADB discovery and `tcpip:<port>` switch
                    }
                }

                // Step 2: Need Wireless ADB TLS session to send `tcpip:<port>`
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    setFailureState(TcpAdbStatus.ADB_UNAVAILABLE, tcpPort, tcpPortReachable = false)
                    return@withLock false
                }

                if (!ShizukuSettings.hasStoredAdbKey()) {
                    Log.i(TAG, "No stored ADB key found; waiting for Wireless ADB pairing")
                    setFailureState(TcpAdbStatus.WAITING_FOR_PAIRING, tcpPort, tcpPortReachable = false)
                    return@withLock false
                }

                _uiState.update {
                    it.copy(
                        enabled = true,
                        status = TcpAdbStatus.SWITCHING_TO_TCP,
                        tcpPort = tcpPort,
                        isBusy = true
                    )
                }

                // Only nudge Wireless Debugging on when TCP port 5555 is unavailable and permission exists
                if (appContext.checkSelfPermission(WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED) {
                    runCatching {
                        val cr = appContext.contentResolver
                        Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1)
                        Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
                        Settings.Global.putLong(cr, "adb_allowed_connection_time", 0L)
                    }
                }

                val tlsPort = AdbStarterHelper.discoverWirelessAdbPort(appContext, timeoutMs = 12_000L)
                if (tlsPort == null) {
                    Log.w(TAG, "Wireless ADB TLS service not discovered within timeout")
                    setFailureState(TcpAdbStatus.ADB_UNAVAILABLE, tcpPort, tcpPortReachable = false)
                    return@withLock false
                }

                // Step 3 & 4: Connect via TLS with saved key and send `tcpip:<port>` service request
                val key = try {
                    AdbStarterHelper.loadKey()
                } catch (e: AdbKeyException) {
                    Log.e(TAG, "Failed to load ADB key", e)
                    setFailureState(TcpAdbStatus.WAITING_FOR_PAIRING, tcpPort, tcpPortReachable = false)
                    return@withLock false
                }

                val switchResult = runCatching {
                    val tlsClient = AdbClient(
                        host = AdbStarterHelper.LOCALHOST,
                        port = tlsPort,
                        key = key,
                        connectTimeoutMs = 5000,
                        readTimeoutMs = 10000,
                        allowPublicKeyOffer = false
                    )
                    AdbStarterHelper.withCancellableClient(tlsClient) { adb ->
                        adb.connect()
                        Log.i(TAG, "Connected to Wireless ADB TLS port $tlsPort; sending tcpip:$tcpPort")
                        val reply = adb.switchToTcpIp(tcpPort)
                        Log.i(TAG, "tcpip:$tcpPort response: '$reply'")
                        reply
                    }
                }

                switchResult.onFailure { error ->
                    if (error is CancellationException) throw error
                    Log.e(TAG, "Failed to send tcpip:$tcpPort over TLS port $tlsPort", error)
                    val failureStatus = when (error) {
                        is SSLProtocolException, is SSLException, is AdbPairingRequiredException ->
                            TcpAdbStatus.WAITING_FOR_PAIRING
                        is AdbAuthorizationRequiredException ->
                            TcpAdbStatus.AUTHORIZATION_REQUIRED
                        else ->
                            TcpAdbStatus.ADB_UNAVAILABLE
                    }
                    setFailureState(failureStatus, tcpPort, tcpPortReachable = false)
                    return@withLock false
                }

                // Step 5 & 6: Wait for adbd restart and local TCP port availability with finite backoff
                _uiState.update {
                    it.copy(
                        enabled = true,
                        status = TcpAdbStatus.CONNECTING_LOCAL_ADB,
                        tcpPort = tcpPort,
                        isBusy = true
                    )
                }

                val portReady = waitForTcpPortReachable(tcpPort)
                if (!portReady) {
                    Log.w(TAG, "TCP port $tcpPort did not become reachable after tcpip switch")
                    setFailureState(TcpAdbStatus.ADB_UNAVAILABLE, tcpPort, tcpPortReachable = false)
                    return@withLock false
                }

                // Step 7, 8, 9: Connect to 127.0.0.1:<port>, execute Starter.internalCommand, verify pingBinder()
                connectLocalAndStartServer(tcpPort, maxAttempts = CONNECT_AFTER_SWITCH_ATTEMPTS)
            } catch (e: CancellationException) {
                _uiState.update { it.copy(isBusy = false) }
                throw e
            }
        }
    }

    /**
     * Disables TCP ADB Persistent Mode:
     * 1. Turns off setting & cancels any automatic recovery immediately.
     * 2. Sends ADB protocol `usb:` service request over local TCP ADB to stop TCP listening.
     * 3. Handles expected `adbd` restart disconnect.
     * 4. Verifies that the TCP port actually stopped listening; reports failure explicitly if not.
     */
    suspend fun disableTcpMode(context: Context): DisableTcpResult {
        ShizukuSettings.setTcpModeEnabled(false)
        cancelActiveOperation()

        val tcpPort = ShizukuSettings.getTcpPort()

        return operationMutex.withLock {
            _uiState.update {
                it.copy(
                    enabled = false,
                    status = TcpAdbStatus.DISABLING,
                    tcpPort = tcpPort,
                    isBusy = true
                )
            }

            try {
                val initiallyOpen = withContext(Dispatchers.IO) {
                    AdbStarterHelper.isPortReachable(AdbStarterHelper.LOCALHOST, tcpPort, timeoutMs = 400)
                }
                if (!initiallyOpen) {
                    _uiState.value = TcpAdbUiState(
                        enabled = false,
                        status = TcpAdbStatus.DISABLED,
                        tcpPort = tcpPort,
                        tcpPortReachable = false,
                        adbAuthenticated = false,
                        serviceRunning = runCatching { Shizuku.pingBinder() }.getOrDefault(false),
                        isBusy = false
                    )
                    return@withLock DisableTcpResult.AlreadyClosed
                }

                val key = try {
                    AdbStarterHelper.loadKey()
                } catch (e: AdbKeyException) {
                    Log.e(TAG, "Failed to load ADB key while disabling TCP mode", e)
                    markDisableFailed(tcpPort)
                    return@withLock DisableTcpResult.Failed(DisableFailureReason.USB_REQUEST_FAILED)
                }

                val usbRequestResult = runCatching {
                    val client = AdbClient(
                        host = AdbStarterHelper.LOCALHOST,
                        port = tcpPort,
                        key = key,
                        connectTimeoutMs = 3000,
                        readTimeoutMs = 5000,
                        allowPublicKeyOffer = false
                    )
                    AdbStarterHelper.withCancellableClient(client) { adb ->
                        adb.connect()
                        val reply = adb.switchToUsb()
                        Log.i(TAG, "usb: response: '$reply'")
                    }
                }

                val failure = usbRequestResult.exceptionOrNull()
                if (failure is CancellationException) throw failure
                if (failure is AdbAuthorizationRequiredException) {
                    Log.w(TAG, "Cannot send usb: because local TCP ADB requires authorization")
                    markDisableFailed(tcpPort)
                    return@withLock DisableTcpResult.Failed(DisableFailureReason.AUTHORIZATION_REQUIRED)
                }

                // Verify that adbd actually closed the TCP listener
                val closed = waitForTcpPortClosed(tcpPort)
                if (closed) {
                    Log.i(TAG, "Verified TCP port $tcpPort is closed")
                    _uiState.value = TcpAdbUiState(
                        enabled = false,
                        status = TcpAdbStatus.DISABLED,
                        tcpPort = tcpPort,
                        tcpPortReachable = false,
                        adbAuthenticated = false,
                        serviceRunning = runCatching { Shizuku.pingBinder() }.getOrDefault(false),
                        isBusy = false
                    )
                    DisableTcpResult.Success
                } else {
                    val reason = if (failure != null) {
                        Log.w(TAG, "usb: request failed and port $tcpPort is still open", failure)
                        DisableFailureReason.USB_REQUEST_FAILED
                    } else {
                        Log.w(TAG, "usb: request sent but port $tcpPort is still reachable")
                        DisableFailureReason.PORT_STILL_OPEN
                    }
                    markDisableFailed(tcpPort)
                    DisableTcpResult.Failed(reason)
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(enabled = false, status = TcpAdbStatus.DISABLED, isBusy = false) }
                throw e
            }
        }
    }

    /**
     * Device boot recovery path:
     * 1. First checks whether local TCP ADB (`127.0.0.1:<port>`) survived reboot and is authorized.
     * 2. If unavailable and system conditions allow (`WRITE_SECURE_SETTINGS` on Android 13+),
     *    reuses Wireless ADB discovery to re-initialize TCP mode (falling back to starting directly
     *    over the discovered TLS port if TCP re-initialization cannot complete unattended).
     */
    suspend fun tryBootRecovery(context: Context): Boolean {
        val appContext = context.applicationContext
        if (!ShizukuSettings.isTcpModeEnabled() || ShizukuSettings.isUserStopped()) {
            return false
        }
        if (Shizuku.pingBinder()) return true

        val tcpPort = ShizukuSettings.getTcpPort()

        return operationMutex.withLock {
            if (Shizuku.pingBinder()) return@withLock true

            // Step 1: Try existing local TCP ADB without touching Wi-Fi or Wireless Debugging
            when (AdbStarterHelper.probeTcpAdb(port = tcpPort)) {
                AdbStarterHelper.TcpProbeResult.AUTHORIZED -> {
                    Log.i(TAG, "Boot: Local TCP ADB port $tcpPort is available; starting Shizuku directly")
                    val startRes = AdbStarterHelper.startServerViaAdb(
                        port = tcpPort,
                        allowPublicKeyOffer = false
                    )
                    if (startRes.isSuccess) {
                        ShizukuSettings.setLastLaunchMode(LaunchMethod.ADB)
                        _uiState.value = TcpAdbUiState(
                            enabled = true,
                            status = TcpAdbStatus.ENABLED,
                            tcpPort = tcpPort,
                            tcpPortReachable = true,
                            adbAuthenticated = true,
                            serviceRunning = true,
                            isBusy = false
                        )
                        return@withLock true
                    }
                }
                AdbStarterHelper.TcpProbeResult.AUTHORIZATION_REQUIRED -> {
                    Log.w(TAG, "Boot: Local TCP ADB port $tcpPort requires manual authorization")
                    setFailureState(TcpAdbStatus.AUTHORIZATION_REQUIRED, tcpPort, tcpPortReachable = true)
                    return@withLock false
                }
                AdbStarterHelper.TcpProbeResult.UNREACHABLE -> {
                    Log.i(TAG, "Boot: Local TCP ADB port $tcpPort is not listening after reboot")
                }
            }

            // Step 2: Fallback to Wireless ADB boot flow only when system conditions are met
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                appContext.checkSelfPermission(WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED
            ) {
                setFailureState(TcpAdbStatus.ADB_UNAVAILABLE, tcpPort, tcpPortReachable = false)
                return@withLock false
            }

            val cr = appContext.contentResolver
            runCatching {
                Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
                Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1)
                Settings.Global.putLong(cr, "adb_allowed_connection_time", 0L)
            }

            if (Settings.Global.getInt(cr, "adb_wifi_enabled", 0) != 1) {
                setFailureState(TcpAdbStatus.ADB_UNAVAILABLE, tcpPort, tcpPortReachable = false)
                return@withLock false
            }

            val tlsPort = AdbStarterHelper.discoverWirelessAdbPort(appContext, timeoutMs = 10_000L)
                ?: run {
                    setFailureState(TcpAdbStatus.ADB_UNAVAILABLE, tcpPort, tcpPortReachable = false)
                    return@withLock false
                }

            val key = try {
                AdbStarterHelper.loadKey()
            } catch (_: AdbKeyException) {
                setFailureState(TcpAdbStatus.WAITING_FOR_PAIRING, tcpPort, tcpPortReachable = false)
                return@withLock false
            }

            // Attempt to re-enable TCP mode via the discovered TLS port
            val switched = runCatching {
                val tlsClient = AdbClient(
                    host = AdbStarterHelper.LOCALHOST,
                    port = tlsPort,
                    key = key,
                    connectTimeoutMs = 4000,
                    readTimeoutMs = 8000,
                    allowPublicKeyOffer = false
                )
                AdbStarterHelper.withCancellableClient(tlsClient) { adb ->
                    adb.connect()
                    adb.switchToTcpIp(tcpPort)
                }
            }.isSuccess

            if (switched && waitForTcpPortReachable(tcpPort, maxAttempts = 6)) {
                val tcpStart = AdbStarterHelper.startServerViaAdb(
                    port = tcpPort,
                    allowPublicKeyOffer = false
                )
                if (tcpStart.isSuccess) {
                    ShizukuSettings.setLastLaunchMode(LaunchMethod.ADB)
                    _uiState.value = TcpAdbUiState(
                        enabled = true,
                        status = TcpAdbStatus.ENABLED,
                        tcpPort = tcpPort,
                        tcpPortReachable = true,
                        adbAuthenticated = true,
                        serviceRunning = true,
                        isBusy = false
                    )
                    return@withLock true
                }
            }

            // Fallback: start directly on the discovered TLS port if TCP re-init wasn't immediately usable
            val fallbackStart = AdbStarterHelper.startServerViaAdb(
                port = tlsPort,
                allowPublicKeyOffer = false
            )
            if (fallbackStart.isSuccess) {
                ShizukuSettings.setLastLaunchMode(LaunchMethod.ADB)
                _uiState.update { it.copy(serviceRunning = true, isBusy = false) }
                return@withLock true
            }

            setFailureState(TcpAdbStatus.ADB_UNAVAILABLE, tcpPort, tcpPortReachable = false)
            false
        }
    }

    private suspend fun recoverLocalTcpOnly(
        context: Context,
        allowPublicKeyOffer: Boolean
    ): Boolean {
        val tcpPort = ShizukuSettings.getTcpPort()
        return operationMutex.withLock {
            if (!ShizukuSettings.isTcpModeEnabled() || ShizukuSettings.isUserStopped()) {
                return@withLock false
            }
            if (Shizuku.pingBinder()) {
                onBinderReceived()
                return@withLock true
            }

            _uiState.update {
                it.copy(
                    enabled = true,
                    status = TcpAdbStatus.CONNECTING_LOCAL_ADB,
                    tcpPort = tcpPort,
                    isBusy = true
                )
            }

            when (AdbStarterHelper.probeTcpAdb(port = tcpPort)) {
                AdbStarterHelper.TcpProbeResult.AUTHORIZED -> {
                    val result = AdbStarterHelper.startServerViaAdb(
                        port = tcpPort,
                        allowPublicKeyOffer = allowPublicKeyOffer
                    )
                    if (result.isSuccess) {
                        ShizukuSettings.setLastLaunchMode(LaunchMethod.ADB)
                        _uiState.value = TcpAdbUiState(
                            enabled = true,
                            status = TcpAdbStatus.ENABLED,
                            tcpPort = tcpPort,
                            tcpPortReachable = true,
                            adbAuthenticated = true,
                            serviceRunning = true,
                            isBusy = false
                        )
                        true
                    } else {
                        val failure = result.exceptionOrNull()
                        val status = if (failure is AdbAuthorizationRequiredException) {
                            TcpAdbStatus.AUTHORIZATION_REQUIRED
                        } else {
                            TcpAdbStatus.ADB_UNAVAILABLE
                        }
                        setFailureState(status, tcpPort, tcpPortReachable = true)
                        false
                    }
                }
                AdbStarterHelper.TcpProbeResult.AUTHORIZATION_REQUIRED -> {
                    setFailureState(TcpAdbStatus.AUTHORIZATION_REQUIRED, tcpPort, tcpPortReachable = true)
                    false
                }
                AdbStarterHelper.TcpProbeResult.UNREACHABLE -> {
                    val status = if (!ShizukuSettings.hasStoredAdbKey()) {
                        TcpAdbStatus.WAITING_FOR_PAIRING
                    } else {
                        TcpAdbStatus.ADB_UNAVAILABLE
                    }
                    setFailureState(status, tcpPort, tcpPortReachable = false)
                    false
                }
            }
        }
    }

    private suspend fun connectLocalAndStartServer(
        tcpPort: Int,
        maxAttempts: Int
    ): Boolean {
        var attemptDelayMs = 500L
        var lastError: Throwable? = null

        for (attempt in 1..maxAttempts) {
            if (attempt > 1) {
                delay(attemptDelayMs)
                attemptDelayMs = (attemptDelayMs * 1.5).toLong().coerceAtMost(1500L)
            }

            _uiState.update {
                it.copy(
                    enabled = true,
                    status = TcpAdbStatus.CONNECTING_LOCAL_ADB,
                    tcpPort = tcpPort,
                    tcpPortReachable = true,
                    isBusy = true
                )
            }

            val result = AdbStarterHelper.startServerViaAdb(
                host = AdbStarterHelper.LOCALHOST,
                port = tcpPort,
                allowPublicKeyOffer = true,
                onAuthorizationRequired = {
                    _uiState.update {
                        it.copy(
                            enabled = true,
                            status = TcpAdbStatus.AUTHORIZATION_REQUIRED,
                            tcpPort = tcpPort,
                            tcpPortReachable = true,
                            adbAuthenticated = false,
                            isBusy = true
                        )
                    }
                }
            )

            if (result.isSuccess) {
                ShizukuSettings.setLastLaunchMode(LaunchMethod.ADB)
                _uiState.value = TcpAdbUiState(
                    enabled = true,
                    status = TcpAdbStatus.ENABLED,
                    tcpPort = tcpPort,
                    tcpPortReachable = true,
                    adbAuthenticated = true,
                    serviceRunning = true,
                    isBusy = false
                )
                return true
            }

            val error = result.exceptionOrNull()
            if (error is CancellationException) throw error
            lastError = error

            // Never retry authorization or key failures in a loop (prevents dialog spam)
            if (error is AdbAuthorizationRequiredException) {
                setFailureState(TcpAdbStatus.AUTHORIZATION_REQUIRED, tcpPort, tcpPortReachable = true)
                return false
            }
            if (error is AdbKeyException) {
                setFailureState(TcpAdbStatus.WAITING_FOR_PAIRING, tcpPort, tcpPortReachable = true)
                return false
            }

            val transient = error is ConnectException || error is EOFException || error is SocketException
            if (!transient) {
                break
            }
            Log.d(TAG, "Transient local ADB start failure on attempt $attempt/$maxAttempts: ${error?.message}")
        }

        val stillReachable = withContext(Dispatchers.IO) {
            AdbStarterHelper.isPortReachable(AdbStarterHelper.LOCALHOST, tcpPort, timeoutMs = 400)
        }
        Log.w(TAG, "Failed to start Shizuku over local TCP port $tcpPort", lastError)
        setFailureState(TcpAdbStatus.ADB_UNAVAILABLE, tcpPort, tcpPortReachable = stillReachable)
        return false
    }

    private suspend fun waitForTcpPortReachable(
        tcpPort: Int,
        maxAttempts: Int = TCP_WAIT_MAX_ATTEMPTS
    ): Boolean {
        delay(TCP_WAIT_INITIAL_DELAY_MS)
        var backoffMs = 400L
        for (attempt in 1..maxAttempts) {
            val reachable = withContext(Dispatchers.IO) {
                AdbStarterHelper.isPortReachable(AdbStarterHelper.LOCALHOST, tcpPort, timeoutMs = 400)
            }
            if (reachable) {
                Log.i(TAG, "TCP port $tcpPort became reachable on attempt $attempt/$maxAttempts")
                return true
            }
            if (attempt < maxAttempts) {
                delay(backoffMs)
                backoffMs = (backoffMs + 150L).coerceAtMost(1200L)
            }
        }
        return false
    }

    private suspend fun waitForTcpPortClosed(tcpPort: Int): Boolean {
        for (attempt in 1..DISABLE_VERIFY_ATTEMPTS) {
            delay(DISABLE_VERIFY_INTERVAL_MS)
            val reachable = withContext(Dispatchers.IO) {
                AdbStarterHelper.isPortReachable(AdbStarterHelper.LOCALHOST, tcpPort, timeoutMs = 300)
            }
            if (!reachable) {
                return true
            }
        }
        return false
    }

    private fun setFailureState(
        status: TcpAdbStatus,
        tcpPort: Int,
        tcpPortReachable: Boolean
    ) {
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        _uiState.value = TcpAdbUiState(
            enabled = ShizukuSettings.isTcpModeEnabled(),
            status = status,
            tcpPort = tcpPort,
            tcpPortReachable = tcpPortReachable,
            adbAuthenticated = false,
            serviceRunning = running,
            isBusy = false
        )
    }

    private fun markDisableFailed(tcpPort: Int) {
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        _uiState.value = TcpAdbUiState(
            enabled = false,
            status = TcpAdbStatus.DISABLED,
            tcpPort = tcpPort,
            tcpPortReachable = true,
            adbAuthenticated = false,
            serviceRunning = running,
            isBusy = false
        )
    }

    private fun reserveAutoRecoverySlot(): Boolean {
        val now = System.currentTimeMillis()
        synchronized(recoveryLock) {
            if (now - lastAutoRecoveryAttemptMs < MIN_AUTO_RECOVERY_INTERVAL_MS) {
                return false
            }
            if (now - autoRecoveryWindowStartMs > AUTO_RECOVERY_WINDOW_MS) {
                autoRecoveryWindowStartMs = now
                autoRecoveryAttemptsInWindow = 0
            }
            if (autoRecoveryAttemptsInWindow >= MAX_AUTO_RECOVERIES_PER_WINDOW) {
                return false
            }
            autoRecoveryAttemptsInWindow++
            lastAutoRecoveryAttemptMs = now
            return true
        }
    }

    private fun launchTracked(block: suspend () -> Unit) {
        val job = scope.launch {
            try {
                block()
            } catch (_: CancellationException) {
            } catch (t: Throwable) {
                Log.e(TAG, "Unexpected error in tracked TCP ADB operation", t)
            }
        }
        activeJob = job
    }

    private fun cancelActiveOperation() {
        activeJob?.cancel()
        activeJob = null
    }
}
