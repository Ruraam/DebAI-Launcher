package dev.omalauncher

import android.content.Context
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest

class LauncherUpdates(
    @Suppress("UNUSED_PARAMETER") context: Context,
) {
    val available = false
    val checking = false
    val failed = false
    val version: String? = null

    fun check(force: Boolean = false) {}

    fun start(launcher: ActivityResultLauncher<IntentSenderRequest>) {}

    fun onResult(resultCode: Int) {}
}
