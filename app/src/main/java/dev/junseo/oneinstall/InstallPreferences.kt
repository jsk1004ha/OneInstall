package dev.junseo.oneinstall

import android.content.Context
import android.os.Build
import dev.junseo.oneinstall.ui.UiEngine
import dev.junseo.oneinstall.ui.UiSettings

/** Advanced settings cannot survive invisibly when the user returns to normal mode. */
internal object InstallPolicy {
    fun effective(settings: UiSettings, sdk: Int): UiSettings = settings.copy(
        grantRuntimePermissions = settings.advancedMode && settings.grantRuntimePermissions,
        bypassLowTargetSdkBlock = settings.advancedMode && sdk >= 34 && settings.bypassLowTargetSdkBlock,
    )

    fun engine(preference: UiEngine, settings: UiSettings, hasObb: Boolean, adbReady: Boolean): UiEngine {
        if (hasObb || (settings.advancedMode && (settings.grantRuntimePermissions || settings.bypassLowTargetSdkBlock))) return UiEngine.ADB
        if (settings.advancedMode && preference != UiEngine.AUTO) return preference
        return if (adbReady) UiEngine.ADB else UiEngine.SYSTEM
    }
}

internal class InstallPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("install_preferences", Context.MODE_PRIVATE)

    fun read(): UiSettings = InstallPolicy.effective(UiSettings(
        advancedMode = prefs.getBoolean("advanced", false),
        grantRuntimePermissions = prefs.getBoolean("grant_runtime", false),
        bypassLowTargetSdkBlock = prefs.getBoolean("low_target", false),
        continueOnFailure = prefs.getBoolean("continue_failure", true),
        cleanupAfterInstall = prefs.getBoolean("cleanup", true),
    ), Build.VERSION.SDK_INT)

    fun engine(): UiEngine = if (read().advancedMode)
        runCatching { UiEngine.valueOf(prefs.getString("engine", UiEngine.AUTO.name)!!) }.getOrDefault(UiEngine.AUTO)
    else UiEngine.AUTO

    fun save(value: UiSettings): UiSettings {
        val effective = InstallPolicy.effective(value, Build.VERSION.SDK_INT)
        prefs.edit().putBoolean("advanced", effective.advancedMode)
            .putBoolean("grant_runtime", effective.grantRuntimePermissions)
            .putBoolean("low_target", effective.bypassLowTargetSdkBlock)
            .putBoolean("continue_failure", effective.continueOnFailure)
            .putBoolean("cleanup", effective.cleanupAfterInstall)
            .apply { if (!effective.advancedMode) putString("engine", UiEngine.AUTO.name) }.apply()
        return effective
    }

    fun saveEngine(engine: UiEngine) {
        prefs.edit().putString("engine", if (read().advancedMode) engine.name else UiEngine.AUTO.name).apply()
    }
}
