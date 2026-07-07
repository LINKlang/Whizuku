package moe.shizuku.manager.home

import android.content.pm.PackageManager
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import moe.shizuku.manager.BuildConfig
import moe.shizuku.manager.Manifest
import moe.shizuku.manager.model.ServiceStatus
import moe.shizuku.manager.adb.AdbMdns
import moe.shizuku.manager.utils.Logger.LOGGER
import moe.shizuku.manager.utils.ShizukuSystemApis
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import rikka.lifecycle.Resource
import rikka.shizuku.Shizuku
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

class HomeViewModel : ViewModel() {

    private val _serviceStatus = MutableLiveData<Resource<ServiceStatus>>()
    val serviceStatus = _serviceStatus as LiveData<Resource<ServiceStatus>>

    private val _wadbPort = MutableLiveData<Int>()
    val wadbPort = _wadbPort as LiveData<Int>

    var userStopped: Boolean = false

    private var adbMdns: AdbMdns? = null
    private var pollingJob: Job? = null

    fun startAutoActivateDiscovery(context: android.content.Context, force: Boolean = false) {
        if (force) stopAutoActivateDiscovery()
        if (adbMdns != null) return
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) return

        adbMdns = AdbMdns(context, AdbMdns.TLS_CONNECT) { port ->
            if (port > 0) {
                _wadbPort.postValue(port)
            }
        }
        adbMdns?.start()

        startPolling()
    }

    private fun startPolling() {
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch(Dispatchers.IO) {
            var lastRestartTime = System.currentTimeMillis()
            while (isActive) {
                // 1. Check common port 5555
                if (isPortReachable("127.0.0.1", 5555)) {
                    _wadbPort.postValue(5555)
                    break
                }

                // 2. Heartbeat: Restart mDNS every 10 seconds if no port found
                if (System.currentTimeMillis() - lastRestartTime > 10000) {
                    adbMdns?.stop()
                    delay(500)
                    adbMdns?.start()
                    lastRestartTime = System.currentTimeMillis()
                }

                delay(5000) // Poll every 5 seconds
            }
        }
    }

    private fun isPortReachable(host: String, port: Int): Boolean = try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), 2000)
            true
        }
    } catch (e: IOException) {
        false
    }

    fun consumeWadbPort() {
        _wadbPort.postValue(-1)
    }

    fun stopAutoActivateDiscovery() {
        adbMdns?.stop()
        adbMdns = null
        pollingJob?.cancel()
        pollingJob = null
    }

    override fun onCleared() {
        super.onCleared()
        stopAutoActivateDiscovery()
    }

    private fun load(): ServiceStatus {
        val binderStarted = Shizuku.pingBinder()
        LOGGER.d("HomeViewModel: pingBinder: $binderStarted, getBinder: ${Shizuku.getBinder()}")

        if (!binderStarted) {
            return ServiceStatus()
        }

        val uid = Shizuku.getUid()
        val apiVersion = Shizuku.getVersion()
        val patchVersion = Shizuku.getServerPatchVersion().let { if (it < 0) 0 else it }
        val seContext = if (apiVersion >= 6) {
            try {
                Shizuku.getSELinuxContext()
            } catch (tr: Throwable) {
                LOGGER.w(tr, "getSELinuxContext")
                null
            }
        } else null
        val permissionTest =
            Shizuku.checkRemotePermission("android.permission.GRANT_RUNTIME_PERMISSIONS") == PackageManager.PERMISSION_GRANTED

        // Before a526d6bb, server will not exit on uninstall, manager installed later will get not permission
        // Run a random remote transaction here, report no permission as not running
        ShizukuSystemApis.checkPermission(Manifest.permission.API_V23, BuildConfig.APPLICATION_ID, 0)
        return ServiceStatus(uid, apiVersion, patchVersion, seContext, permissionTest)
    }

    fun reload() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val status = load()
                _serviceStatus.postValue(Resource.success(status))
            } catch (e: CancellationException) {

            } catch (e: Throwable) {
                _serviceStatus.postValue(Resource.error(e, ServiceStatus()))
            }
        }
    }
}
