package com.example.chatui

import android.content.Context

/** Checks that the existing Termux installation is available. */
object TermuxLauncher {
    fun isInstalled(context: Context): Boolean = try {
        context.packageManager.getPackageInfo("com.termux", 0)
        true
    } catch (_: Exception) {
        false
    }
}
