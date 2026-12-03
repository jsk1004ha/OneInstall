package dev.junseo.oneinstall.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real Compose interactions; device pairing and package installation are deliberately not invoked. */
@RunWith(AndroidJUnit4::class)
class ConsumerFlowDeviceTest {
    @get:Rule val compose = createComposeRule()

    private val apk = UiPackage(
        id = "consumer-apk", label = "설치 확인용 앱", packageName = "dev.junseo.oneinstall.fixture",
        versionName = "1.0", sizeBytes = 8192,
    )

    @Test
    fun normalApkInstallHasNoDeveloperOptionsAndCallsInstall() {
        var installCalls = 0
        compose.setContent {
            OneInstallApp(
                UiState(packages = listOf(apk), diagnostics = "DIAGNOSTIC_SENTINEL"),
                object : UiActions { override fun install() { installCalls++ } },
            )
        }
        compose.onNodeWithTag("engine_auto").assertDoesNotExist()
        compose.onNodeWithTag("grant_runtime_permissions").assertDoesNotExist()
        compose.onNodeWithText("오류·작업 로그 보기").assertDoesNotExist()
        compose.onNodeWithText("DIAGNOSTIC_SENTINEL").assertDoesNotExist()
        compose.onNodeWithText("앱 추출").assertDoesNotExist()
        compose.onNodeWithText("테스트용 APK 설치").assertDoesNotExist()
        compose.onNodeWithTag("install_selected").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, installCalls) }
        compose.onNodeWithTag("open_wireless").assertDoesNotExist()
    }

    @Test
    fun advancedOptionsRequireSettingsOptInAndDisableEmitsClearedOptions() {
        var state by mutableStateOf(UiState(packages = listOf(apk)))
        var lastSettings: UiSettings? = null
        val actions = object : UiActions {
            override fun updateSettings(settings: UiSettings) {
                lastSettings = settings
                state = state.copy(settings = settings, engine = if (settings.advancedMode) state.engine else UiEngine.AUTO)
            }
        }
        compose.setContent { OneInstallApp(state, actions) }
        compose.onNodeWithTag("settings").performClick()
        compose.onNodeWithTag("advanced_mode").performScrollTo().assertIsOff()
        compose.onNodeWithTag("grant_runtime_permissions").assertDoesNotExist()
        compose.onNodeWithText("오류·작업 로그 보기").assertDoesNotExist()

        compose.onNodeWithTag("advanced_mode").performClick()
        compose.onNodeWithTag("grant_runtime_permissions").performScrollTo().assertIsOff().performClick()
        compose.onNodeWithTag("grant_runtime_permissions").assertIsOn()
        compose.onNodeWithText("오류·작업 로그 보기").performScrollTo().assertIsDisplayed()

        compose.onNodeWithTag("advanced_mode").performScrollTo().performClick()
        compose.runOnIdle {
            assertNotNull(lastSettings)
            assertFalse(lastSettings!!.advancedMode)
            assertFalse(lastSettings!!.grantRuntimePermissions)
            assertFalse(lastSettings!!.bypassLowTargetSdkBlock)
            assertEquals(UiEngine.AUTO, state.engine)
        }
        compose.onNodeWithTag("engine_auto").assertDoesNotExist()
        compose.onNodeWithTag("grant_runtime_permissions").assertDoesNotExist()
        compose.onNodeWithText("오류·작업 로그 보기").assertDoesNotExist()
    }

    @Test
    fun unpairedXapkRoutesToConnectionBeforeAttemptingInstall() {
        var installCalls = 0
        compose.setContent {
            OneInstallApp(
                UiState(packages = listOf(apk.copy(obbCount = 1, obbBytes = 1024))),
                object : UiActions { override fun install() { installCalls++ } },
            )
        }
        compose.onNodeWithText("연결하고 설치하기").assertIsDisplayed()
        compose.onNodeWithTag("install_selected").performClick()
        compose.onNodeWithTag("open_wireless").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, installCalls) }
    }

    @Test
    fun partialDataResultRetriesOnlyDataAfterDismissal() {
        val callbacks = mutableListOf<String>()
        var state by mutableStateOf(UiState(
            packages = listOf(apk.copy(obbCount = 1, obbBytes = 1024, pendingData = true)),
            connection = UiConnection(paired = true),
            result = UiResult(false, "추가 데이터가 남아 있어요", "앱은 설치됐어요.", partial = true, retryPackageId = apk.id),
        ))
        compose.setContent {
            OneInstallApp(state, object : UiActions {
                override fun dismissResult() { callbacks += "dismiss"; state = state.copy(result = null) }
                override fun retryData(packageId: String) { callbacks += "data:$packageId" }
                override fun install() { callbacks += "install" }
            })
        }
        compose.onNodeWithText("추가 데이터 재시도").performClick()
        compose.runOnIdle { assertEquals(listOf("dismiss", "data:${apk.id}"), callbacks) }
    }
}
