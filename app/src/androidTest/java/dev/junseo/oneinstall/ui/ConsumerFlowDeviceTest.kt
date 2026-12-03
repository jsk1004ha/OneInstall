package dev.junseo.oneinstall.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.junseo.oneinstall.packages.CheckStatus
import dev.junseo.oneinstall.packages.CompatibilityCheck
import dev.junseo.oneinstall.packages.CompatibilityReport
import dev.junseo.oneinstall.packages.PackageAnalysis
import dev.junseo.oneinstall.packages.PreparationReport
import dev.junseo.oneinstall.packages.SplitDecision
import dev.junseo.oneinstall.packages.SplitSelectionReport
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

    private val mib = 1024L * 1024
    private val analyzed = apk.copy(
        sizeBytes = 3 * mib, splitCount = 2, obbCount = 1, obbBytes = mib,
        analysis = PackageAnalysis(
            splits = SplitSelectionReport(listOf(
                SplitDecision("base.apk", null, 2 * mib, true, "기본 앱 파일"),
                SplitDecision("config.arm64_v8a.apk", "config.arm64_v8a", mib, true, "기기에 맞는 CPU"),
                SplitDecision("config.x86.apk", "config.x86", 5 * mib, false, "기기와 다른 CPU"),
            ), selectedAbi = "arm64-v8a"),
            compatibility = CompatibilityReport(listOf(
                CompatibilityCheck("android", "Android 버전", CheckStatus.PASS, "기기가 앱의 최소 Android 버전을 지원해요."),
                CompatibilityCheck("installed_version", "기존 앱 버전", CheckStatus.UNKNOWN, "기존 앱 정보를 조회하지 못해 비교를 완료하지 못했어요."),
            ), estimatedInstallBytes = 18 * mib, availableBytes = 100 * mib),
            preparation = PreparationReport(sourceBytes = 9 * mib, sourceCopiedBytes = 9 * mib, extractedApkBytes = 3 * mib, avoidedApkBytes = 5 * mib),
        ),
    )

    private fun captureAnalysisScreen(name: String) {
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.takeScreenshot()?.useBitmap { bitmap ->
            val target = java.io.File(instrumentation.targetContext.getExternalFilesDir(null), name)
            target.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private inline fun android.graphics.Bitmap.useBitmap(block: (android.graphics.Bitmap) -> Unit) {
        try { block(this) } finally { recycle() }
    }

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

    @Test
    fun basicModeShowsSplitObbAndDetailedAnalysisWithoutDeveloperOptIn() {
        compose.setContent { OneInstallApp(UiState(packages = listOf(analyzed)), object : UiActions {}) }
        compose.onNodeWithTag("split_count_${apk.id}", useUnmergedTree = true).performScrollTo().assertTextEquals("분할 APK 3개 중 2개 선택")
        compose.onNodeWithTag("obb_count_${apk.id}", useUnmergedTree = true).assertTextEquals("추가 데이터 1개 · 1.0 MB")
        // The action-bar sum includes APK and OBB once: 3 MiB + 1 MiB.
        compose.onNodeWithText("4.0 MB").assertIsDisplayed()
        captureAnalysisScreen("v021-analysis-queue.png")
        compose.onNodeWithTag("analysis_summary_${apk.id}").performScrollTo().performClick()
        compose.onNodeWithTag("compatibility_heading").assertIsDisplayed()
        compose.onNodeWithTag("toggle_compatibility").performScrollTo().performClick()
        compose.onNodeWithTag("compatibility_installed_version").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("기존 앱 정보를 조회하지 못해 비교를 완료하지 못했어요.").assertIsDisplayed()
        captureAnalysisScreen("v021-compatibility-report.png")
        compose.onNodeWithTag("grant_runtime_permissions").assertDoesNotExist()
        compose.onNodeWithText("최소 Android API").assertDoesNotExist()

        compose.onNodeWithTag("split_selection_summary").performScrollTo().assertTextEquals("전체 3개 중 2개 선택")
        compose.onNodeWithTag("toggle_split_details").performScrollTo().performClick()
        compose.onNodeWithText("제외 · 5.0 MB · 기기와 다른 CPU").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("avoided_extraction").performScrollTo().assertTextEquals("필요 없는 APK 5.0 MB는 추출하지 않았어요.")
        compose.onNodeWithTag("toggle_preparation").performScrollTo().performClick()
        compose.onNodeWithText("원본 임시 복사").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("전송 버퍼").assertDoesNotExist()
    }

    @Test
    fun blockedCompatibilityDisablesInstallButAllowsRemovingPackage() {
        var installCalls = 0
        var removed: String? = null
        val blocked = apk.copy(analysis = PackageAnalysis(compatibility = CompatibilityReport(listOf(
            CompatibilityCheck("android", "Android 버전", CheckStatus.BLOCKED, "이 앱은 더 높은 Android 버전이 필요해요."),
        ))))
        compose.setContent {
            OneInstallApp(UiState(packages = listOf(blocked)), object : UiActions {
                override fun install() { installCalls++ }
                override fun removePackage(id: String) { removed = id }
            })
        }
        compose.onNodeWithTag("install_selected").assertIsNotEnabled()
        compose.onNodeWithTag("install_blocker_notice").assertIsDisplayed()
        compose.onNodeWithContentDescription("${apk.label} 선택 해제").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(0, installCalls); assertEquals(apk.id, removed) }
    }

    @Test
    fun pendingDataCanRetryWithoutReapplyingAnOldApkCompatibilityBlocker() {
        val pending = analyzed.copy(pendingData = true, analysis = analyzed.analysis!!.copy(compatibility = CompatibilityReport(listOf(
            CompatibilityCheck("android", "Android 버전", CheckStatus.BLOCKED, "이전 앱 분석 결과"),
        ))))
        compose.setContent {
            OneInstallApp(UiState(packages = listOf(pending), connection = UiConnection(status = UiConnectionStatus.CONNECTED, paired = true)), object : UiActions {})
        }
        compose.onNodeWithTag("install_selected").assertIsEnabled()
        compose.onNodeWithTag("install_blocker_notice").assertDoesNotExist()
        compose.onNodeWithText("1.0 MB").assertIsDisplayed()
    }
}
