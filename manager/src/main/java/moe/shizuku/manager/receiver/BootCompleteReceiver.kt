package moe.shizuku.manager.receiver

import android.Manifest.permission.WRITE_SECURE_SETTINGS
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.annotation.RequiresApi
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import moe.shizuku.manager.AppConstants
import moe.shizuku.manager.ShizukuSettings
import moe.shizuku.manager.ShizukuSettings.LaunchMethod
import moe.shizuku.manager.adb.AdbStarterHelper
import moe.shizuku.manager.adb.TcpAdbManager
import moe.shizuku.manager.ktx.TAG
import moe.shizuku.manager.starter.Starter
import moe.shizuku.manager.utils.NotificationHelper
import moe.shizuku.manager.utils.UserHandleCompat
import rikka.shizuku.Shizuku

class BootCompleteReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (Intent.ACTION_LOCKED_BOOT_COMPLETED != action
            && Intent.ACTION_BOOT_COMPLETED != action) {
            return
        }

        if (UserHandleCompat.myUserId() > 0 || Shizuku.pingBinder()) return

        if (ShizukuSettings.isUserStopped()) {
            Log.i(AppConstants.TAG, "Boot: Skipping auto-start because user stopped service")
            return
        }

        if (ShizukuSettings.getLastLaunchMode() == LaunchMethod.ROOT) {
            rootStart(context)
        } else if (action == Intent.ACTION_LOCKED_BOOT_COMPLETED) {
            // Defer ADB / TCP key decryption until after user unlock (BOOT_COMPLETED)
            Log.d(AppConstants.TAG, "Boot: Deferring ADB/TCP boot start until ACTION_BOOT_COMPLETED")
        } else if (ShizukuSettings.isTcpModeEnabled()) {
            tcpModeStart(context)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU // https://r.android.com/2128832
            && context.checkSelfPermission(WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
            && ShizukuSettings.getLastLaunchMode() == LaunchMethod.ADB) {
            adbStart(context)
        } else {
            Log.w(AppConstants.TAG, "No support start on boot")
        }
    }

    private fun rootStart(context: Context) {
        if (!Shell.getShell().isRoot) {
            Shell.getCachedShell()?.close()
            return
        }

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                Log.d(AppConstants.TAG, "Boot: Starting with root...")
                val result = Shell.cmd(Starter.internalCommand).exec()
                if (result.isSuccess) {
                    var success = false
                    for (i in 1..20) {
                        delay(500)
                        if (Shizuku.pingBinder()) {
                            success = true
                            break
                        }
                    }
                    if (success) {
                        Log.i(AppConstants.TAG, "Boot: Root start succeeded.")
                        NotificationHelper.notifyServiceStarted(context)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    private fun tcpModeStart(context: Context) {
        val appContext = context.applicationContext
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val started = withTimeoutOrNull(25_000L) {
                    TcpAdbManager.tryBootRecovery(appContext)
                } == true
                if (started) {
                    Log.i(AppConstants.TAG, "Boot: TCP mode start succeeded.")
                    NotificationHelper.notifyServiceStarted(appContext)
                } else {
                    Log.w(AppConstants.TAG, "Boot: TCP mode boot recovery did not start service.")
                }
            } catch (e: Throwable) {
                Log.w(AppConstants.TAG, "Boot: TCP mode start failed: ${e.message}")
            } finally {
                pending.finish()
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun adbStart(context: Context) {
        val appContext = context.applicationContext
        val cr = appContext.contentResolver
        Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
        Settings.Global.putInt(cr, Settings.Global.ADB_ENABLED, 1)
        Settings.Global.putLong(cr, "adb_allowed_connection_time", 0L)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (Settings.Global.getInt(cr, "adb_wifi_enabled", 0) == 1) {
                    val port = AdbStarterHelper.discoverWirelessAdbPort(appContext, timeoutMs = 10_000L)
                    if (port != null && AdbStarterHelper.start(AdbStarterHelper.LOCALHOST, port)) {
                        Log.i(AppConstants.TAG, "Boot: ADB start succeeded.")
                        NotificationHelper.notifyServiceStarted(appContext)
                    }
                }
            } catch (e: Throwable) {
                Log.w(AppConstants.TAG, "Boot: ADB start failed: ${e.message}")
            } finally {
                pending.finish()
            }
        }
    }
}
