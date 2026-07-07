package moe.shizuku.manager.utils

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import moe.shizuku.manager.AppConstants
import moe.shizuku.manager.R
import moe.shizuku.manager.home.HomeActivity

object NotificationHelper {

    fun initChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return
        }

        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        
        val statusChannel = NotificationChannel(
            AppConstants.NOTIFICATION_CHANNEL_STATUS,
            context.getString(R.string.notification_channel_service_status),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            setShowBadge(false)
        }
        
        nm.createNotificationChannel(statusChannel)
    }

    fun notifyServiceStarted(context: Context, callerPackage: String? = null) {
        initChannels(context)

        val intent = Intent(context, HomeActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                PendingIntent.FLAG_IMMUTABLE
            else
                PendingIntent.FLAG_UPDATE_CURRENT
        )

        val contentText = if (callerPackage != null) {
            val appLabel = try {
                val pm = context.packageManager
                val info = pm.getApplicationInfo(callerPackage, 0)
                pm.getApplicationLabel(info).toString()
            } catch (e: Exception) {
                callerPackage
            }
            context.getString(R.string.notification_service_start_succeed_by_app, appLabel)
        } else {
            context.getString(R.string.notification_service_start_succeed)
        }

        val notificationBuilder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, AppConstants.NOTIFICATION_CHANNEL_STATUS)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }

        val notification = notificationBuilder
            .setSmallIcon(R.drawable.ic_system_icon)
            .setContentTitle(context.getString(R.string.notification_service_start_succeed_title))
            .setContentText(contentText)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setColor(context.getColor(R.color.notification))
            .let {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    @Suppress("DEPRECATION")
                    it.setPriority(Notification.PRIORITY_DEFAULT)
                }
                it.build()
            }

        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.notify(AppConstants.NOTIFICATION_ID_STATUS, notification)
    }
}
