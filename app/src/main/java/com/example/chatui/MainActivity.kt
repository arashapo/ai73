package com.example.chatui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.chatui.ui.AppRoot

class MainActivity : ComponentActivity() {

    companion object {
        private const val TERMUX_RUN_COMMAND_PERMISSION =
            "com.termux.permission.RUN_COMMAND"
        private const val REQUEST_TERMUX_PERMISSION = 2401
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { AppRoot() }

        requestTermuxPermissionIfNeeded()
    }

    private fun requestTermuxPermissionIfNeeded() {
        if (ContextCompat.checkSelfPermission(
                this,
                TERMUX_RUN_COMMAND_PERMISSION
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(TERMUX_RUN_COMMAND_PERMISSION),
                REQUEST_TERMUX_PERMISSION
            )
        }
    }
}
