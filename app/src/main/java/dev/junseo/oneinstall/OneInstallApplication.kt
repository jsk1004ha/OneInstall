package dev.junseo.oneinstall

import android.app.Application

class OneInstallApplication : Application() {
    val controller: InstallController by lazy { InstallController(this) }
}
