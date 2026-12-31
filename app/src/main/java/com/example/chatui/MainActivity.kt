package com.example.chatui

import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.chatui.ui.AppRoot

class MainActivity : ComponentActivity() {
    companion object {
        private const val TERMUX_RUN_COMMAND_PERMISSION = "com.termux.permission.RUN_COMMAND"
        private const val REQUEST_TERMUX_PERMISSION = 2401
    }

    private val screenCaptureLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val data = result.data
            if (result.resultCode == RESULT_OK && data != null) {
                val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
                    putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                    putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
                }
                try {
                    ContextCompat.startForegroundService(this, serviceIntent)
                } catch (e: Exception) {
                    sendCaptureError("شروع سرویس مشاهده صفحه ممکن نشد: ${e.message ?: "خطای نامشخص"}")
                }
            } else {
                sendCaptureError("مجوز مشاهده صفحه لغو شد.")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppRoot(onScreenCaptureRequested = {
                val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
            })
        }
        requestTermuxPermissionIfNeeded()
    }

    private fun sendCaptureError(message: String) {
        sendBroadcast(Intent(ScreenCaptureService.ACTION_CAPTURE_RESULT).setPackage(packageName).apply {
            putExtra(ScreenCaptureService.EXTRA_ERROR, message)
        })
    }

    private fun requestTermuxPermissionIfNeeded() {
        if (ContextCompat.checkSelfPermission(
                this, TERMUX_RUN_COMMAND_PERMISSION
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this, arrayOf(TERMUX_RUN_COMMAND_PERMISSION), REQUEST_TERMUX_PERMISSION
            )
        }
    }
}
