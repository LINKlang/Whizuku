package moe.shizuku.manager

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Build
import android.text.TextUtils
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import moe.shizuku.manager.utils.EmptySharedPreferencesImpl
import moe.shizuku.manager.utils.EnvironmentUtils
import java.util.Locale

object ShizukuSettings {
    const val NAME = "settings"
    const val NIGHT_MODE = "night_mode"
    const val LANGUAGE = "language"
    const val KEEP_START_ON_BOOT = "start_on_boot"
    const val ITEM_WIRELESS_ADB = "item_wireless_adb"
    const val ITEM_ADB = "item_adb"
    const val ITEM_TERMINAL = "item_terminal"
    const val AUTO_ACTIVATE_WADB = "auto_activate_wadb"

    private lateinit var preferences: SharedPreferences
    
    var isBlackNightTheme by mutableStateOf(false)
        private set
        
    var isUsingSystemColor by mutableStateOf(false)
        private set

    fun initialize(context: Context?) {
        val storageContext = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            context?.createDeviceProtectedStorageContext()
        } else {
            context
        }

        val wrapper = object : ContextWrapper(storageContext) {
            override fun getSharedPreferences(namePrefix: String, mode: Int): SharedPreferences {
                return try {
                    super.getSharedPreferences(namePrefix, mode)
                } catch (e: Exception) {
                    EmptySharedPreferencesImpl()
                }
            }
        }

        preferences = wrapper.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        
        // Initialize reactive states
        isBlackNightTheme = preferences.getBoolean("black_night_theme", context?.let { EnvironmentUtils.isWatch(it) } ?: false)
        isUsingSystemColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S 
                && preferences.getBoolean("use_system_color", true)
    }

    @JvmStatic
    fun getPreferences(): SharedPreferences =
        if (this::preferences.isInitialized) preferences else EmptySharedPreferencesImpl()

    object LaunchMethod {
        const val UNKNOWN = -1
        const val ROOT = 0
        const val ADB = 1
    }

    fun getLastLaunchMode(): Int {
        return getPreferences().getInt("mode", LaunchMethod.UNKNOWN)
    }

    fun setLastLaunchMode(method: Int) {
        getPreferences().edit().putInt("mode", method).apply()
    }

    fun isItemVisible(key: String): Boolean {
        return getPreferences().getBoolean(key, true)
    }

    fun setItemVisible(key: String, visible: Boolean) {
        getPreferences().edit().putBoolean(key, visible).apply()
    }

    fun isAutoActivateWadbEnabled(): Boolean {
        return getPreferences().getBoolean(AUTO_ACTIVATE_WADB, false)
    }

    fun setAutoActivateWadbEnabled(enabled: Boolean) {
        getPreferences().edit().putBoolean(AUTO_ACTIVATE_WADB, enabled).apply()
    }

    fun setBlackNightThemeState(enabled: Boolean) {
        isBlackNightTheme = enabled
        getPreferences().edit().putBoolean("black_night_theme", enabled).apply()
    }

    fun setUsingSystemColorState(enabled: Boolean) {
        isUsingSystemColor = enabled
        getPreferences().edit().putBoolean("use_system_color", enabled).apply()
    }

    fun getNightMode(): Int {
        return getPreferences().getInt(NIGHT_MODE, AppCompatDelegate.MODE_NIGHT_YES)
    }

    @JvmStatic
    fun getLocale(): Locale {
        val tag = getPreferences().getString(LANGUAGE, null)
        if (TextUtils.isEmpty(tag) || "SYSTEM" == tag) {
            return Locale.getDefault()
        }
        return Locale.forLanguageTag(tag)
    }
}
