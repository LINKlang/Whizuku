package moe.shizuku.manager.adb

import android.util.Log
import kotlinx.coroutines.delay
import moe.shizuku.manager.ShizukuSettings
import moe.shizuku.manager.starter.Starter
import rikka.shizuku.Shizuku
import java.net.ConnectException

object AdbStarterHelper {

    private const val TAG = "AdbStarterHelper"

    /**
     * Attempts to start the Shizuku server via Wireless ADB on the specified port.
     * This requires the device to be already paired.
     */
    suspend fun start(host: String = "127.0.0.1", port: Int): Boolean {
        Log.i(TAG, "Attempting Wireless ADB activation on $host:$port")

        val key = try {
            AdbKey(PreferenceAdbKeyStore(ShizukuSettings.getPreferences()), "shizuku")
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to load ADB keys: ${e.message}")
            return false
        }

        return try {
            AdbClient(host, port, key).run {
                connect()
                Log.d(TAG, "Connected to ADB, sending starter command...")
                shellCommand(Starter.internalCommand) {
                    val output = String(it)
                    Log.v(TAG, "Starter Output: $output")
                }
                close()
            }
            Log.i(TAG, "Wireless ADB activation command sent. Waiting for service...")

            // Wait for service to be active
            var success = false
            for (i in 1..20) { // 10 seconds max
                delay(500)
                if (Shizuku.pingBinder()) {
                    success = true
                    Log.i(TAG, "Service detected after ${i * 500}ms")
                    break
                }
            }

            if (!success) {
                Log.w(TAG, "Service not detected after 10 seconds.")
            }
            success
        } catch (e: ConnectException) {
            Log.e(TAG, "Failed to connect to ADB port $port: ${e.message}")
            false
        } catch (e: Exception) {
            Log.e(TAG, "Error during Wireless ADB activation: ${e.message}")
            false
        }
    }
}
