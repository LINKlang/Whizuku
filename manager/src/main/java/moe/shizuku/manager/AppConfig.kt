package moe.shizuku.manager

import android.os.Build

object AppConfig {
    val isMiWatch5Mode = Build.MODEL == "M2505W1" || Build.MODEL == "M2501W1"
}
