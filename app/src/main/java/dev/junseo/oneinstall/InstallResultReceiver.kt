package dev.junseo.oneinstall

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        (context.applicationContext as OneInstallApplication).controller.handleNativeResult(intent)
    }
}
