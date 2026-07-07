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
import moe.shizuku.manager.adb.AdbMdns
import moe.shizuku.manager.adb.AdbStarterHelper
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

        // 2. Wireless ADB Fallback (for non-rooted, paired devices)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Log.w(TAG, "Linkage: Wireless ADB activation requires Android 11+")
            return
        }

        // Auto-enable WADB if we have the permission
        if (context.checkSelfPermission(WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED) {
            Log.d(TAG, "Linkage: Auto-enabling Wireless ADB via WRITE_SECURE_SETTINGS.")
            val cr = context.contentResolver
            Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
            Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1)
            Settings.Global.putLong(cr, "adb_allowed_connection_time", 0L)
        }

        val pendingResult = goAsync()
        kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            val host = "127.0.0.1"
            var adbMdns: AdbMdns? = null
            var portFound = false

            // Replicate manual discovery behavior
            val observer = androidx.lifecycle.Observer<Int> { port ->
                if (port > 0 && !portFound) {
                    portFound = true
                    kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        Log.d(TAG, "Linkage: Port $port discovered, starting ADB activation.")
                        if (AdbStarterHelper.start(host, port)) {
                            NotificationHelper.notifyServiceStarted(context, caller)
                        }
                        adbMdns?.stop()
                        pendingResult.finish()
                    }
                }
            }

            adbMdns = AdbMdns(context, AdbMdns.TLS_CONNECT, observer)
            adbMdns.start()

            // Discovery timeout (10 seconds for better reliability in linkage)
            delay(10000)
            if (!portFound) {
                Log.w(TAG, "Linkage: Wireless ADB port discovery timed out.")
                adbMdns.stop()
                pendingResult.finish()
            }
        }
    }
}
