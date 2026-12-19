package moe.shizuku.manager.linkage

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.Manifest.permission.WRITE_SECURE_SETTINGS
import android.provider.Settings
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.shizuku.manager.ShizukuSettings
import moe.shizuku.manager.adb.AdbMdns
import moe.shizuku.manager.adb.AdbStarterHelper
import moe.shizuku.manager.adb.TcpAdbManager
import moe.shizuku.manager.authorization.AuthorizationManager
import moe.shizuku.manager.starter.Starter
import moe.shizuku.manager.utils.NotificationHelper
import rikka.shizuku.Shizuku

class WysLinkageReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "ShizukuLinkage"

        // Actions
        const val ACTION_ACTIVATE = "moe.shizuku.manager.action.ACTIVATE"

        // Extras
        const val EXTRA_CALLER_PACKAGE = "callerPackage"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        
        if (action == ACTION_ACTIVATE) {
            val tracedCaller = getTracedSenderPackage()
            val providedCaller = intent.getStringExtra(EXTRA_CALLER_PACKAGE)
            
            Log.d(TAG, "Linkage: Activation request received. Traced: $tracedCaller, Provided: $providedCaller")
            
            // Priority: Traced > Provided
            val caller = tracedCaller ?: providedCaller
            handleActivate(context, caller)
        }
    }

    private fun getTracedSenderPackage(): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) { // Android 14+
            try {
                return javaClass.getMethod("getSentFromPackage").invoke(this) as? String
            } catch (e: Exception) {
                Log.w(TAG, "Failed to call getSentFromPackage: ${e.message}")
            }
        }

        // Fallback to hidden getSendingPackage for older versions
        return try {
            val method = BroadcastReceiver::class.java.getDeclaredMethod("getSendingPackage")
            method.isAccessible = true
            method.invoke(this) as? String
        } catch (e: Exception) {
            Log.w(TAG, "Failed to trace sender package via reflection: ${e.message}")
            null
        }
    }

    @OptIn(DelicateCoroutinesApi::class)
    private fun handleActivate(context: Context, caller: String? = null) {
        Log.i(TAG, "Linkage: Universal activation triggered.")

        if (Shell.getShell().isRoot) {
            Log.d(TAG, "Linkage: Attempting Root activation with auto-ADB enablement.")
            Shell.cmd("settings put global adb_enabled 1", "settings put global adb_wifi_enabled 1").exec()
            
            val pendingResult = goAsync()
            kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val result = Shell.cmd(Starter.internalCommand).exec()
                if (result.isSuccess) {
                    Log.i(TAG, "Linkage: Activation command sent via Root. Waiting for service...")
                    var success = false
                    for (i in 1..20) {
                        delay(500)
                        if (Shizuku.pingBinder()) {
                            success = true
                            break
                        }
                    }
                    if (success) {
                        Log.i(TAG, "Linkage: Root activation confirmed.")
                        NotificationHelper.notifyServiceStarted(context, caller)
                    } else {
                        Log.w(TAG, "Linkage: Root activation command succeeded but service not detected.")
                    }
                } else {
                    Log.e(TAG, "Linkage: Root activation failed with code ${result.code}")
                }
                pendingResult.finish()
            }
            return
        }

        // 2. Local TCP ADB priority when TCP Mode is enabled (works offline without Wi-Fi or mDNS)
        TcpAdbManager.onManualStartInitiated()
        val appContext = context.applicationContext
        val pendingResult = goAsync()
        kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                if (ShizukuSettings.isTcpModeEnabled()) {
                    val tcpPort = ShizukuSettings.getTcpPort()
                    if (AdbStarterHelper.probeTcpAdb(tcpPort) == AdbStarterHelper.TcpProbeResult.AUTHORIZED) {
                        Log.i(TAG, "Linkage: Using local TCP ADB on port $tcpPort.")
                        if (AdbStarterHelper.start(AdbStarterHelper.LOCALHOST, tcpPort)) {
                            NotificationHelper.notifyServiceStarted(appContext, caller)
                            return@launch
                        }
                    }
                }

                // 3. Wireless ADB Fallback (for non-rooted, paired devices)
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    Log.w(TAG, "Linkage: Wireless ADB activation requires Android 11+")
                    return@launch
                }

                if (appContext.checkSelfPermission(WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED) {
                    Log.d(TAG, "Linkage: Auto-enabling Wireless ADB via WRITE_SECURE_SETTINGS.")
                    val cr = appContext.contentResolver
                    Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
                    Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1)
                    Settings.Global.putLong(cr, "adb_allowed_connection_time", 0L)
                }

                val port = AdbStarterHelper.discoverWirelessAdbPort(appContext, timeoutMs = 10_000L)
                if (port != null) {
                    Log.d(TAG, "Linkage: Port $port discovered, starting ADB activation.")
                    if (AdbStarterHelper.start(AdbStarterHelper.LOCALHOST, port)) {
                        NotificationHelper.notifyServiceStarted(appContext, caller)
                    }
                } else {
                    Log.w(TAG, "Linkage: Wireless ADB port discovery timed out.")
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
