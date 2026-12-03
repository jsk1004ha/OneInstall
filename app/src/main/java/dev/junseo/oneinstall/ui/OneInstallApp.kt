package dev.junseo.oneinstall.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.junseo.oneinstall.packages.CheckStatus
import dev.junseo.oneinstall.packages.CompatibilityCheck
import dev.junseo.oneinstall.packages.CompatibilityReport
import dev.junseo.oneinstall.packages.PackageAnalysis
import dev.junseo.oneinstall.packages.SplitDecision
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private val ScreenLabels = listOf("설치", "연결", "기록")
private val ScreenIcons = listOf(Icons.Rounded.FileDownload, Icons.Rounded.Wifi, Icons.Rounded.History)

@Composable
fun OneInstallApp(state: UiState, actions: UiActions) {
    OneInstallTheme {
        var destination by rememberSaveable { mutableIntStateOf(0) }
        var showSettings by rememberSaveable { mutableStateOf(false) }
        var inspectedPackage by remember { mutableStateOf<UiPackage?>(null) }
        val snackbar = remember { SnackbarHostState() }
        BackHandler(enabled = destination != 0 && !showSettings && inspectedPackage == null && state.result == null) { destination = 0 }
        LaunchedEffect(state.message) {
            state.message?.let {
                snackbar.showSnackbar(it)
                actions.consumeMessage()
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 840.dp
            Row(Modifier.fillMaxSize()) {
                if (wide) {
                    NavigationRail(
                        modifier = Modifier.fillMaxHeight().width(96.dp),
                        containerColor = MaterialTheme.colorScheme.surface,
                        header = {
                            Spacer(Modifier.height(24.dp))
                            AppMark(40)
                            Spacer(Modifier.height(40.dp))
                        },
                    ) {
                        ScreenLabels.forEachIndexed { index, label ->
                            NavigationRailItem(
                                selected = destination == index,
                                onClick = { destination = index },
                                icon = { Icon(ScreenIcons[index], contentDescription = null) },
                                label = { Text(label) },
                                modifier = Modifier.padding(vertical = 6.dp).testTag("nav_$index"),
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
                            )
                        }
                    }
                }
                Scaffold(
                    modifier = Modifier.weight(1f),
                    containerColor = MaterialTheme.colorScheme.background,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbar) },
                    topBar = { AppHeader(wide, onSettings = { showSettings = true }) },
                    bottomBar = {
                        Column {
                            if (destination == 0 && state.packages.isNotEmpty() && state.result == null) {
                                InstallActionBar(state, actions, wide) { destination = 1 }
                            }
                            if (!wide) {
                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                    tonalElevation = 0.dp,
                                ) {
                                    ScreenLabels.forEachIndexed { index, label ->
                                        NavigationBarItem(
                                            selected = destination == index,
                                            onClick = { destination = index },
                                            icon = { Icon(ScreenIcons[index], contentDescription = null) },
                                            label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                                            modifier = Modifier.testTag("nav_$index"),
                                            colors = NavigationBarItemDefaults.colors(
                                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    },
                ) { padding ->
                    Box(
                        Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        when (destination) {
                            0 -> InstallScreen(state, actions, wide, onConnection = { destination = 1 }, onInspect = { inspectedPackage = it })
                            1 -> ConnectionScreen(state.connection, actions, wide, onDone = { destination = 0 })
                            else -> HistoryScreen(state.history, actions, wide, onPick = { destination = 0; actions.pickFiles() })
                        }
                    }
                }
            }
        }
        if (showSettings) SettingsSheet(state, actions, onDismiss = { showSettings = false })
        inspectedPackage?.let { inspected ->
            val pkg = state.packages.firstOrNull { it.id == inspected.id } ?: inspected
            PackageSheet(pkg, state.settings.advancedMode, onDismiss = { inspectedPackage = null })
        }
        state.result?.let { InstallResultDialog(it, actions, state.connection.needsPairing()) { destination = 1 } }
    }
}

@Composable
private fun AppHeader(wide: Boolean, onSettings: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.background) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = if (wide) 36.dp else 24.dp).heightIn(min = 68.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!wide) {
                AppMark(30)
                Spacer(Modifier.width(10.dp))
            }
            Text("OneInstall", fontSize = 21.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.7).sp)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onSettings, modifier = Modifier.testTag("settings")) {
                Icon(Icons.Rounded.Settings, "설정", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun AppMark(size: Int) {
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape((size * .32f).dp)).background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.FileDownload, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size((size * .67f).dp))
    }
}

@Composable
private fun InstallScreen(
    state: UiState,
    actions: UiActions,
    wide: Boolean,
    onConnection: () -> Unit,
    onInspect: (UiPackage) -> Unit,
) {
    val busy = state.operationBusy()
    Column(
        Modifier.widthIn(max = 1080.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = if (wide) 36.dp else 20.dp).padding(top = 12.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        if (wide) {
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1.2f), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    PickFileCard(state.importing, busy, actions::pickFiles)
                    state.progress?.let { ProgressCard(it, actions::cancel) }
                    if (state.packages.isNotEmpty()) PackageSelectionCard(state, actions, onInspect, onConnection)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    AutomaticInstallCard(state)
                    if (state.showConnectionSummary()) ConnectionSummary(state.connection, onConnection)
                    PrivacyFootnote()
                }
            }
        } else {
            PickFileCard(state.importing, busy, actions::pickFiles)
            state.progress?.let { ProgressCard(it, actions::cancel) }
            if (state.packages.isNotEmpty()) PackageSelectionCard(state, actions, onInspect, onConnection)
            if (state.packages.isEmpty()) AutomaticInstallCard(state)
            if (state.showConnectionSummary()) ConnectionSummary(state.connection, onConnection)
            PrivacyFootnote()
        }
    }
}

@Composable
private fun PickFileCard(importing: Boolean, busy: Boolean, onPick: () -> Unit) {
    AppCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("설치는\n간단하게", style = MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.height(12.dp))
                Text("설치할 파일을 골라주세요.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            InstallIllustration(Modifier.size(112.dp))
        }
        Spacer(Modifier.height(26.dp))
        PrimaryButton(
            text = if (importing) "파일을 확인하고 있어요" else "파일 선택하기",
            onClick = onPick,
            enabled = !busy,
            loading = importing,
            icon = if (importing) null else Icons.Rounded.Add,
            modifier = Modifier.testTag("pick_files"),
        )
        Spacer(Modifier.height(14.dp))
        Text(
            "APK · APKS · XAPK · APKM",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

/** Original vector artwork; no remote images and no bitmap decode at startup. */
@Composable
private fun InstallIllustration(modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val weak = MaterialTheme.colorScheme.primaryContainer
    Canvas(modifier.semantics { contentDescription = "파일 설치" }) {
        val u = size.minDimension / 112f
        drawCircle(weak, radius = 49f * u, center = Offset(57f * u, 58f * u))
        rotate(-9f, pivot = Offset(57f * u, 53f * u)) {
            drawRoundRect(Color(0xFFD7CEFF), Offset(27f * u, 14f * u), Size(55f * u, 68f * u), CornerRadius(11f * u))
            drawRoundRect(Color.White, Offset(31f * u, 19f * u), Size(48f * u, 59f * u), CornerRadius(8f * u))
            drawRoundRect(Color(0xFFE8E3F6), Offset(40f * u, 31f * u), Size(29f * u, 5f * u), CornerRadius(2f * u))
            drawRoundRect(Color(0xFFE8E3F6), Offset(40f * u, 42f * u), Size(22f * u, 5f * u), CornerRadius(2f * u))
        }
        val folder = Path().apply {
            moveTo(20f * u, 57f * u)
            quadraticTo(20f * u, 50f * u, 27f * u, 50f * u)
            lineTo(43f * u, 50f * u)
            lineTo(51f * u, 57f * u)
            lineTo(86f * u, 57f * u)
            quadraticTo(93f * u, 57f * u, 91f * u, 65f * u)
            lineTo(86f * u, 91f * u)
            quadraticTo(85f * u, 98f * u, 78f * u, 98f * u)
            lineTo(30f * u, 98f * u)
            quadraticTo(23f * u, 98f * u, 22f * u, 91f * u)
            close()
        }
        drawPath(folder, Brush.linearGradient(listOf(accent, Color(0xFF9D82FF)), start = Offset(20f * u, 54f * u), end = Offset(90f * u, 103f * u)))
        drawLine(Color.White, Offset(56f * u, 65f * u), Offset(56f * u, 84f * u), 4f * u, StrokeCap.Round)
        drawLine(Color.White, Offset(49f * u, 78f * u), Offset(56f * u, 85f * u), 4f * u, StrokeCap.Round)
        drawLine(Color.White, Offset(63f * u, 78f * u), Offset(56f * u, 85f * u), 4f * u, StrokeCap.Round)
        drawCircle(accent.copy(alpha = .5f), 3f * u, Offset(95f * u, 34f * u))
    }
}

@Composable
private fun ConnectionSummary(connection: UiConnection, onClick: () -> Unit) {
    val connected = connection.status == UiConnectionStatus.CONNECTED
    val working = connection.status in listOf(UiConnectionStatus.CONNECTING, UiConnectionStatus.PAIRING, UiConnectionStatus.DISCOVERING)
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).testTag("connection_summary")) {
        Row(Modifier.padding(22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconTile(Icons.Rounded.Wifi, success = connected)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    when { connected -> "ADB 연결 완료"; working -> connectionTitle(connection.status); connection.paired -> "저장된 연결이 있어요"; else -> "ADB로 설치하려면" },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    when { connected -> "이 기기에 설치할 준비가 됐어요"; working -> "연결 상태 확인하기"; connection.paired -> "필요할 때 다시 연결할 수 있어요"; else -> "처음 한 번, 기기를 연결해요" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun AutomaticInstallCard(state: UiState) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(Icons.Rounded.AutoAwesome)
            Column(Modifier.weight(1f)) {
                Text("설정은 알아서, 설치는 간편하게", style = MaterialTheme.typography.titleMedium)
                Text("파일을 고르면 기기에 맞는 구성을 준비해요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(18.dp))
        listOf("기기에 맞는 분할 파일 자동 선택", "설치 전 호환성과 서명 확인", "필요한 앱 파일만 추출해 임시 용량 절약").forEach { text ->
            Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Check, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
                Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (state.settings.cleanupAfterInstall) {
            Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Check, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
                Text("설치가 끝나면 임시 파일 자동 정리", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun EngineCard(engine: UiEngine, disabled: Boolean, onChange: (UiEngine) -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup()) {
        Text("설치 방식", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        val options = listOf(
            Triple(UiEngine.AUTO, "자동 선택", "필요한 작업과 연결 상태에 맞춰 선택해요"),
            Triple(UiEngine.SYSTEM, "일반 설치", "Android의 설치 확인 화면을 사용해요"),
            Triple(UiEngine.ADB, "ADB 설치", "저장한 기기 연결을 사용해요"),
        )
        options.forEach { (value, title, detail) ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .selectable(selected = engine == value, enabled = !disabled, role = Role.RadioButton, onClick = { onChange(value) })
                    .testTag("engine_${value.name.lowercase()}").padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = engine == value, onClick = null, enabled = !disabled)
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun PrivacyFootnote() {
    Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Icon(Icons.Rounded.Lock, null, modifier = Modifier.size(16.dp).padding(top = 1.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("선택한 파일은 외부 서버로 보내지 않아요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PackageSelectionCard(state: UiState, actions: UiActions, onInspect: (UiPackage) -> Unit, onConnection: () -> Unit) {
    val busy = state.operationBusy()
    var reorder by rememberSaveable { mutableStateOf(false) }
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("설치할 앱", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (state.packages.size > 1) TextButton(onClick = { reorder = !reorder }, enabled = !busy) { Text(if (reorder) "순서 변경 끝" else "순서 변경") }
            SmallPill("${state.packages.size}개")
        }
        if (state.settings.advancedMode && (state.settings.grantRuntimePermissions || state.settings.bypassLowTargetSdkBlock || state.engine != UiEngine.AUTO)) {
            Spacer(Modifier.height(10.dp))
            InfoNotice("설정에서 선택한 고급 설치 옵션을 적용해요.")
        }
        Spacer(Modifier.height(12.dp))
        state.packages.forEachIndexed { index, pkg ->
            key(pkg.id) {
                if (index > 0) HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { onInspect(pkg) }.testTag("inspect_${pkg.id}").padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PackageIcon(pkg)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(pkg.label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${pkg.versionName.ifBlank { "버전 미확인" }} · ${formatBytes(pkg.sizeBytes + pkg.obbBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val splitReport = pkg.analysis?.splits
                            if (splitReport != null && splitReport.totalCount > 1) {
                                Text("분할 APK ${splitReport.totalCount}개 중 ${splitReport.selectedCount}개 선택", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("split_count_${pkg.id}"))
                            } else if (pkg.splitCount > 1) Text("기기에 맞는 파일 ${pkg.splitCount}개", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            if (pkg.obbCount > 0) Text("추가 데이터 ${pkg.obbCount}개 · ${formatBytes(pkg.obbBytes)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("obb_count_${pkg.id}"))
                        }
                    }
                    IconButton(onClick = { actions.removePackage(pkg.id) }, enabled = !busy) {
                        Icon(Icons.Rounded.Close, "${pkg.label} 선택 해제", modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                pkg.analysis?.let { analysis ->
                    AnalysisSummary(analysis.compatibility, onClick = { onInspect(pkg) }, modifier = Modifier.testTag("analysis_summary_${pkg.id}"))
                    Spacer(Modifier.height(8.dp))
                }
                if (reorder && state.packages.size > 1) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { actions.movePackage(pkg.id, -1) }, enabled = !busy && index > 0) { Icon(Icons.Rounded.KeyboardArrowUp, null); Text("앞으로") }
                        TextButton(onClick = { actions.movePackage(pkg.id, 1) }, enabled = !busy && index < state.packages.lastIndex) { Icon(Icons.Rounded.KeyboardArrowDown, null); Text("뒤로") }
                    }
                }
                if (pkg.pendingData) {
                    InfoNotice("앱은 설치됐어요. 추가 데이터 설치만 다시 진행할 수 있어요.")
                    Spacer(Modifier.height(10.dp))
                    WeakButton("추가 데이터 다시 설치", { if (state.connection.needsPairing()) onConnection() else actions.retryData(pkg.id) }, enabled = !busy, icon = Icons.Rounded.Refresh)
                } else if (pkg.warnings.isNotEmpty()) {
                    InfoNotice(pkg.warnings.first(), warning = true)
                }
            }
        }
        TextButton(onClick = actions::pickFiles, enabled = !busy, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 10.dp)) {
            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("파일 더 선택하기")
        }
    }
}

@Composable
private fun PackageIcon(pkg: UiPackage) {
    if (pkg.icon != null) Image(pkg.icon.asImageBitmap(), null, Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)))
    else IconTile(Icons.Rounded.Android)
}

@Composable
private fun InstallActionBar(state: UiState, actions: UiActions, wide: Boolean, onConnection: () -> Unit) {
    val busy = state.operationBusy()
    val needsConnection = state.needsAdb() && state.connection.needsPairing()
    val onlyPendingData = state.packages.all { it.pendingData }
    val blockedCount = state.packages.count { !it.pendingData && it.analysis?.compatibility?.hasBlockers == true }
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 4.dp) {
        Box(Modifier.fillMaxWidth().then(if (wide) Modifier.navigationBarsPadding() else Modifier).padding(horizontal = 24.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                if (!busy) {
                    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${state.packages.size}개 앱", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(formatBytes(state.packages.sumOf { if (it.pendingData) it.obbBytes else it.sizeBytes + it.obbBytes }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (!busy && blockedCount > 0) {
                    Text("설치할 수 없는 앱 ${blockedCount}개를 확인한 뒤 선택에서 빼 주세요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 10.dp).testTag("install_blocker_notice"))
                }
                PrimaryButton(
                    text = when { state.importing -> "파일 확인 중"; state.progress != null -> "설치 진행 중"; busy -> "기기에 연결 중"; blockedCount > 0 -> "호환성 확인 필요"; needsConnection -> "연결하고 설치하기"; onlyPendingData -> "추가 데이터 다시 설치"; state.packages.size == 1 -> "설치하기"; else -> "${state.packages.size}개 앱 설치하기" },
                    onClick = if (needsConnection) onConnection else actions::install,
                    enabled = !busy && blockedCount == 0,
                    loading = busy,
                    modifier = Modifier.testTag("install_selected"),
                )
            }
        }
    }
}

@Composable
private fun ProgressCard(progress: UiProgress, onCancel: () -> Unit) {
    AppCard {
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
                Text(progress.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                progress.fraction?.let { Text("${(it.coerceIn(0f, 1f) * 100).toInt()}%", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary) }
            }
            if (progress.detail.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(progress.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(18.dp))
            if (progress.fraction != null) LinearProgressIndicator(progress = { progress.fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), trackColor = MaterialTheme.colorScheme.primaryContainer)
            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape), trackColor = MaterialTheme.colorScheme.primaryContainer)
            if (progress.cancellable) TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.End)) { Text("취소") }
        }
    }
}

@Composable
private fun ConnectionScreen(connection: UiConnection, actions: UiActions, wide: Boolean, onDone: () -> Unit) {
    var manualPair by rememberSaveable { mutableStateOf(false) }
    var manualConnect by rememberSaveable { mutableStateOf(false) }
    var pairCode by remember { mutableStateOf("") }
    var pairPort by remember { mutableStateOf("") }
    var connectPort by remember { mutableStateOf("") }
    val busy = connection.status in listOf(UiConnectionStatus.PAIRING, UiConnectionStatus.CONNECTING)
    val connected = connection.status == UiConnectionStatus.CONNECTED
    val tablet = wide && LocalConfiguration.current.fontScale < 1.4f
    Column(
        Modifier.widthIn(max = 1080.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = if (wide) 36.dp else 20.dp).padding(top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Column(Modifier.padding(horizontal = 4.dp)) {
            Text(if (connected) "설치할 준비가\n됐어요" else "처음 한 번만\n연결해요", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(10.dp))
            Text("추가 데이터가 있는 앱도 이 기기에서 설치해요. 일반 APK는 연결 없이 설치할 수 있어요.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AppCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                IconTile(if (connected) Icons.Rounded.Check else Icons.Rounded.Wifi, success = connected)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(connectionTitle(connection.status), style = MaterialTheme.typography.titleMedium)
                    Text(
                        connection.detail.ifBlank { if (connection.paired) "이전에 페어링한 정보가 저장되어 있어요." else "아래 순서로 연결을 준비해주세요." },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (connection.status == UiConnectionStatus.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (busy || connection.status == UiConnectionStatus.DISCOVERING) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            }
            if (connected) {
                Spacer(Modifier.height(20.dp))
                PrimaryButton("파일 설치하러 가기", onDone, icon = Icons.AutoMirrored.Rounded.ArrowForward)
                TextButton(onClick = actions::disconnect, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("연결 종료") }
            } else if (connection.paired) {
                Spacer(Modifier.height(20.dp))
                PrimaryButton("저장한 연결로 다시 연결", { actions.connect(null) }, enabled = !busy, loading = busy, modifier = Modifier.testTag("reconnect"))
            }
        }
        if (!connected) {
            val steps: @Composable () -> Unit = {
                AppCard {
                    StepHeader(1, "개발자 옵션 켜기", connection.developerOptionsEnabled)
                    Spacer(Modifier.height(10.dp))
                    Text("설정 → 기기 정보 → 소프트웨어 정보에서 빌드 번호를 7번 눌러주세요.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(14.dp))
                    WeakButton(if (connection.developerOptionsEnabled) "개발자 옵션 확인" else "설정 열기", actions::openDeveloperOptions, modifier = Modifier.testTag("open_developer"))
                    Spacer(Modifier.height(24.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                    Spacer(Modifier.height(24.dp))
                    StepHeader(2, "무선 디버깅 켜기", connection.wirelessDebuggingEnabled)
                    Spacer(Modifier.height(10.dp))
                    Text("Wi-Fi에 연결한 뒤 개발자 옵션에서 무선 디버깅을 켜주세요.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(14.dp))
                    WeakButton("무선 디버깅 설정", actions::openWirelessDebugging, modifier = Modifier.testTag("open_wireless"))
                }
            }
            val pair: @Composable () -> Unit = {
                AppCard {
                    StepHeader(3, "6자리 코드로 연결", connection.paired)
                    Spacer(Modifier.height(12.dp))
                    Text("무선 디버깅에서 ‘페어링 코드로 기기 페어링’을 누른 뒤, 알림에 코드를 입력해주세요.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(20.dp))
                    PrimaryButton("알림으로 코드 입력", actions::startPairingNotification, enabled = !busy, icon = Icons.Rounded.NotificationsNone, modifier = Modifier.testTag("pairing_notifications"))
                    Spacer(Modifier.height(12.dp))
                    Text("설정 화면을 닫지 않고 입력할 수 있어요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = { manualPair = !manualPair; if (manualPair) actions.discover() }, enabled = !busy, contentPadding = PaddingValues(vertical = 12.dp), modifier = Modifier.testTag("manual_pair_toggle")) {
                        Text(if (manualPair) "직접 입력 닫기" else "코드 직접 입력")
                        Icon(if (manualPair) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, Modifier.size(20.dp))
                    }
                    AnimatedVisibility(manualPair) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            InfoNotice("설정 화면이 닫히면 코드가 바뀔 수 있어요. 분할 화면으로 함께 열어주세요.")
                            OutlinedTextField(
                                value = pairCode,
                                onValueChange = { pairCode = it.filter(Char::isDigit).take(6) },
                                label = { Text("6자리 페어링 코드") },
                                singleLine = true,
                                enabled = !busy,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth().testTag("manual_pair_code"),
                            )
                            OutlinedTextField(
                                value = pairPort,
                                onValueChange = { pairPort = it.filter(Char::isDigit).take(5) },
                                label = { Text("페어링 포트 (자동 탐색 가능)") },
                                placeholder = { Text(connection.pairingPort?.toString() ?: "예: 37123") },
                                supportingText = { Text(connection.pairingPort?.let { "발견한 페어링 포트: $it" } ?: "페어링 창의 IP 주소 뒤 숫자예요.") },
                                singleLine = true,
                                enabled = !busy,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth().testTag("manual_pair_port"),
                            )
                            PrimaryButton(
                                "기기 페어링",
                                { val code = pairCode; pairCode = ""; actions.pair(pairPort.toIntOrNull() ?: connection.pairingPort, code) },
                                enabled = !busy && pairCode.length == 6 && (pairPort.isBlank() || pairPort.toIntOrNull()?.let { it in 1..65535 } == true),
                                loading = connection.status == UiConnectionStatus.PAIRING,
                                modifier = Modifier.testTag("pair_connect"),
                            )
                        }
                    }
                }
            }
            if (tablet) Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) { steps() }
                Column(Modifier.weight(1f)) { pair() }
            } else { steps(); pair() }
            AppCard {
                Row(Modifier.fillMaxWidth().clickable { manualConnect = !manualConnect }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("연결이 잘 안 되나요?", style = MaterialTheme.typography.titleMedium)
                        Text("다시 탐색하거나 연결 포트를 입력해요", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(if (manualConnect) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                AnimatedVisibility(manualConnect) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 14.dp)) {
                        WeakButton("기기 다시 찾기", actions::discover, enabled = !busy, icon = Icons.Rounded.Refresh)
                        OutlinedTextField(
                            value = connectPort,
                            onValueChange = { connectPort = it.filter(Char::isDigit).take(5) },
                            label = { Text("연결 포트") },
                            placeholder = { Text(connection.connectionPort?.toString() ?: "예: 40751") },
                            supportingText = { Text("무선 디버깅 첫 화면의 포트예요. 페어링 포트와 달라요.") },
                            singleLine = true,
                            enabled = !busy,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().testTag("manual_connect_port"),
                        )
                        WeakButton("이 포트로 연결", { actions.connect(connectPort.toIntOrNull() ?: connection.connectionPort) }, enabled = !busy && (connectPort.isBlank() || connectPort.toIntOrNull()?.let { it in 1..65535 } == true))
                    }
                }
            }
        }
        InfoNotice("재부팅하거나 Wi-Fi가 바뀌면 무선 디버깅을 다시 켜야 할 수 있어요. 앱의 연결 종료는 무선 디버깅 설정을 끄지 않아요.")
    }
}

@Composable
private fun StepHeader(step: Int, title: String, done: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(30.dp).clip(CircleShape).background(if (done) SuccessGreen.copy(alpha = .12f) else MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            if (done) Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = SuccessGreen)
            else Text(step.toString(), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        }
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun HistoryScreen(history: List<UiHistory>, actions: UiActions, wide: Boolean, onPick: () -> Unit) {
    var selected by remember { mutableStateOf<UiHistory?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    LazyColumn(
        Modifier.widthIn(max = 900.dp).fillMaxWidth(),
        contentPadding = PaddingValues(start = if (wide) 36.dp else 20.dp, end = if (wide) 36.dp else 20.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("설치 기록", style = MaterialTheme.typography.headlineLarge)
                    Spacer(Modifier.height(6.dp))
                    Text("설치 결과를 한곳에서 확인해요.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (history.isNotEmpty()) IconButton(onClick = { confirmClear = true }) { Icon(Icons.Rounded.DeleteOutline, "설치 기록 지우기", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        if (history.isEmpty()) {
            item {
                AppCard {
                    Column(Modifier.fillMaxWidth().padding(vertical = 34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        IconTile(Icons.Rounded.History)
                        Spacer(Modifier.height(24.dp))
                        Text("아직 설치한 앱이 없어요", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(8.dp))
                        Text("첫 번째 앱을 설치하면 여기에 남아요.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(24.dp))
                        WeakButton("파일 선택하기", onPick, modifier = Modifier.widthIn(max = 260.dp))
                    }
                }
            }
        } else {
            items(history, key = { it.id }) { item ->
                Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(20.dp)) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { selected = item }.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        IconTile(when { item.partial -> Icons.Rounded.PendingActions; item.success -> Icons.Rounded.Check; else -> Icons.Rounded.ErrorOutline }, success = item.success && !item.partial, error = !item.success && !item.partial)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(item.versionName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(formatDate(item.timestampMillis), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(when { item.partial -> "데이터 대기"; item.success -> "완료"; else -> "실패" }, style = MaterialTheme.typography.labelMedium, color = when { item.partial -> MaterialTheme.colorScheme.primary; item.success -> SuccessGreen; else -> MaterialTheme.colorScheme.error })
                    }
                }
            }
        }
    }
    selected?.let { item ->
        AlertDialog(
            onDismissRequest = { selected = null },
            title = { Text(item.label) },
            text = { SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Text(item.packageName, style = MaterialTheme.typography.bodySmall); Text(item.detail.ifBlank { if (item.success) "설치가 완료됐어요." else "설치하지 못했어요." }); Text(formatDate(item.timestampMillis), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } } },
            confirmButton = { TextButton(onClick = { selected = null }) { Text("확인") } },
        )
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text("설치 기록을 지울까요?") },
        text = { Text("설치된 앱은 유지돼요. 지운 기록은 복구할 수 없어요.") },
        confirmButton = { TextButton(onClick = { confirmClear = false; actions.clearHistory() }) { Text("기록 지우기") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("취소") } },
    )
}

@Composable
private fun AnalysisSummary(report: CompatibilityReport, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val status = report.summaryStatus()
    Surface(
        color = statusColor(status).copy(alpha = .07f), shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Icon(statusIcon(status), null, Modifier.size(20.dp), tint = statusColor(status))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(report.summaryTitle(), style = MaterialTheme.typography.labelMedium, color = statusColor(status))
                Text("설치 전 분석 결과 보기", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PackageAnalysisContent(packageId: String, analysis: PackageAnalysis, advanced: Boolean) {
    val report = analysis.compatibility
    val splits = analysis.splits
    val preparation = analysis.preparation
    var showChecks by rememberSaveable(packageId) { mutableStateOf(report.hasBlockers) }
    var showSplits by rememberSaveable(packageId) { mutableStateOf(false) }
    var showPreparation by rememberSaveable(packageId) { mutableStateOf(false) }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("설치 전 확인", style = MaterialTheme.typography.titleMedium, modifier = Modifier.testTag("compatibility_heading"))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(statusIcon(report.summaryStatus()), null, Modifier.size(20.dp), tint = statusColor(report.summaryStatus()))
            Text(report.summaryTitle(), style = MaterialTheme.typography.bodyMedium, color = statusColor(report.summaryStatus()))
        }
        if (!showChecks) {
            report.checks.firstOrNull { it.status == CheckStatus.BLOCKED || it.status == CheckStatus.WARNING }?.let {
                Text(it.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        ExpandableReportHeader("항목별 결과 ${report.checks.size}개", showChecks, "toggle_compatibility") { showChecks = !showChecks }
        if (showChecks) {
            report.checks.forEach { check -> CompatibilityCheckRow(check) }
            if (report.checks.isEmpty()) Text("저장된 분석 정보가 없어요. 원본 파일을 다시 선택하면 분석할 수 있어요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("분석은 확인할 수 있는 항목을 미리 점검해요. 실제 설치와 실행 결과는 기기와 앱에 따라 달라질 수 있어요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    if (splits.totalCount > 1) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("분할 APK 자동 선택", style = MaterialTheme.typography.titleMedium)
            Text("전체 ${splits.totalCount}개 중 ${splits.selectedCount}개 선택", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.testTag("split_selection_summary"))
            if (splits.savedBytes > 0) Text("설치에서 제외한 파일 ${formatBytes(splits.savedBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ExpandableReportHeader("선택·제외 이유 보기", showSplits, "toggle_split_details") { showSplits = !showSplits }
            if (showSplits) {
                // The importer bounds this list to 128 entries; it is composed only on demand.
                splits.decisions.sortedByDescending { it.selected }.forEach { decision -> SplitDecisionRow(decision) }
            }
        }
    }

    if (report.estimatedInstallBytes > 0 || preparation.sourceBytes > 0) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("용량과 파일 처리", style = MaterialTheme.typography.titleMedium)
            if (report.estimatedInstallBytes > 0) {
                MetadataRow("설치에 더 필요한 공간", "약 ${formatBytes(report.estimatedInstallBytes)}")
                MetadataRow("분석 시 사용 가능", if (report.availableBytes >= 0) formatBytes(report.availableBytes) else "확인할 수 없음")
                Text("설치용 임시 공간을 포함한 예상치예요. 이미 준비한 파일은 중복으로 계산하지 않아요. 설치 후 앱이 사용하는 용량은 달라질 수 있어요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (preparation.avoidedApkBytes > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Rounded.CheckCircleOutline, null, Modifier.size(18.dp), tint = SuccessGreen)
                    Text("필요 없는 APK ${formatBytes(preparation.avoidedApkBytes)}는 추출하지 않았어요.", style = MaterialTheme.typography.bodySmall, color = SuccessGreen, modifier = Modifier.testTag("avoided_extraction"))
                }
            }
            if (preparation.sourceBytes > 0) {
                ExpandableReportHeader("파일 처리 내역", showPreparation, "toggle_preparation") { showPreparation = !showPreparation }
                if (showPreparation) {
                    MetadataRow("원본 파일", formatBytes(preparation.sourceBytes))
                    MetadataRow("원본 임시 복사", formatBytes(preparation.sourceCopiedBytes))
                    if (preparation.extractedApkBytes > 0) MetadataRow("추출한 앱 파일", formatBytes(preparation.extractedApkBytes))
                    Text(
                        if (preparation.directSourceRead) "원본을 직접 읽어 전체 파일의 임시 복사를 줄였어요."
                        else "파일 접근 방식과 추가 데이터 복구를 고려해 원본의 임시 복사본을 사용했어요.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (advanced) MetadataRow("전송 버퍼", formatBytes(preparation.bufferBytes.toLong()))
                }
            }
        }
    }
}

@Composable
private fun ExpandableReportHeader(title: String, expanded: Boolean, tag: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).testTag(tag).heightIn(min = 48.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (expanded) "접기" else "펼치기", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun CompatibilityCheckRow(check: CompatibilityCheck) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(14.dp).testTag("compatibility_${check.id}"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(check.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(statusLabel(check.status), style = MaterialTheme.typography.labelSmall, color = statusColor(check.status))
        }
        Text(check.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SplitDecisionRow(decision: SplitDecision) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
        Icon(
            if (decision.selected) Icons.Rounded.CheckCircleOutline else Icons.Rounded.RemoveCircleOutline,
            if (decision.selected) "선택" else "제외", Modifier.size(18.dp).padding(top = 1.dp),
            tint = if (decision.selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(decision.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            Text("${if (decision.selected) "선택" else "제외"} · ${formatBytes(decision.sizeBytes)} · ${decision.reason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun CompatibilityReport.summaryStatus(): CheckStatus = when {
    hasBlockers -> CheckStatus.BLOCKED
    warningCount > 0 -> CheckStatus.WARNING
    checks.isEmpty() || checks.any { it.status == CheckStatus.UNKNOWN } -> CheckStatus.UNKNOWN
    else -> CheckStatus.PASS
}

private fun CompatibilityReport.summaryTitle(): String {
    val passed = checks.count { it.status == CheckStatus.PASS }
    val unknown = checks.count { it.status == CheckStatus.UNKNOWN }
    return when {
        hasBlockers -> "설치할 수 없는 항목이 있어요"
        warningCount > 0 -> "주의할 항목 ${warningCount}개"
        checks.isEmpty() -> "분석 정보를 확인할 수 없어요"
        unknown > 0 -> "확인 ${passed}개 · 확인 불가 ${unknown}개"
        else -> "확인 항목 통과"
    }
}

private fun statusLabel(status: CheckStatus): String = when (status) {
    CheckStatus.PASS -> "확인됨"
    CheckStatus.WARNING -> "주의"
    CheckStatus.UNKNOWN -> "확인 불가"
    CheckStatus.BLOCKED -> "설치 불가"
}

private fun statusIcon(status: CheckStatus): ImageVector = when (status) {
    CheckStatus.PASS -> Icons.Rounded.CheckCircleOutline
    CheckStatus.WARNING -> Icons.Rounded.ErrorOutline
    CheckStatus.UNKNOWN -> Icons.AutoMirrored.Rounded.HelpOutline
    CheckStatus.BLOCKED -> Icons.Rounded.Block
}

@Composable
private fun statusColor(status: CheckStatus): Color = when (status) {
    CheckStatus.PASS -> SuccessGreen
    CheckStatus.WARNING -> MaterialTheme.colorScheme.primary
    CheckStatus.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
    CheckStatus.BLOCKED -> MaterialTheme.colorScheme.error
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PackageSheet(pkg: UiPackage, advanced: Boolean, onDismiss: () -> Unit) {
    var showPermissions by rememberSaveable(pkg.id) { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp).testTag("package_details"), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PackageIcon(pkg)
                Column(Modifier.weight(1f)) {
                    Text(pkg.label, style = MaterialTheme.typography.headlineSmall)
                    SelectionContainer { Text(pkg.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            MetadataRow("버전", pkg.versionName.ifBlank { "확인할 수 없음" })
            MetadataRow("앱 파일", "${formatBytes(pkg.sizeBytes)} · ${pkg.splitCount}개")
            if (pkg.obbCount > 0) {
                MetadataRow("추가 데이터", "${formatBytes(pkg.obbBytes)} · ${pkg.obbCount}개")
                MetadataRow("전체 설치 파일", formatBytes(pkg.sizeBytes + pkg.obbBytes))
            }
            pkg.analysis?.let { PackageAnalysisContent(pkg.id, it, advanced) }
            if (pkg.pendingData) InfoNotice("앱 설치는 완료됐어요. 추가 데이터 설치를 마치면 사용할 수 있어요.")
            if (advanced) {
                MetadataRow("최소 Android API", pkg.minSdk.toString())
                if (pkg.targetSdk > 0) MetadataRow("대상 Android API", pkg.targetSdk.toString())
            }
            pkg.warnings.forEach { InfoNotice(it, warning = true) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { showPermissions = !showPermissions }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("요청하는 권한 ${pkg.permissions.size}개", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Icon(if (showPermissions) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = if (showPermissions) "권한 접기" else "권한 펼치기")
            }
            if (showPermissions) {
                if (pkg.permissions.isEmpty()) Text("표시할 요청 권한이 없어요.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { pkg.permissions.forEach { permission ->
                    Column {
                        Text(permissionTitle(permission), style = MaterialTheme.typography.bodySmall)
                        if (advanced) Text(permission, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } } }
            }
            if (advanced && pkg.certificateSha256.isNotBlank()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text("서명 인증서 SHA-256", style = MaterialTheme.typography.titleMedium)
                SelectionContainer { Text(formatFingerprints(pkg.certificateSha256), fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Text("서명 지문으로 앱의 출처를 비교할 수 있어요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            PrimaryButton("확인", onDismiss)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(state: UiState, actions: UiActions, onDismiss: () -> Unit) {
    var forgetConfirm by remember { mutableStateOf(false) }
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }
    val busy = state.operationBusy()
    val settings = state.settings
    LaunchedEffect(settings.advancedMode) { if (!settings.advancedMode) showDiagnostics = false }
    BackHandler(enabled = showDiagnostics) { showDiagnostics = false }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surface) {
        if (showDiagnostics && settings.advancedMode) {
            DiagnosticsContent(state, actions) { showDiagnostics = false }
        } else {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Text("설정", style = MaterialTheme.typography.headlineMedium)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppMark(44)
                    Column { Text("OneInstall", style = MaterialTheme.typography.titleMedium); Text(state.versionName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                Text("설치 편의", style = MaterialTheme.typography.titleMedium)
                SettingsSwitch("실패해도 다음 앱 계속 설치", "한 앱에 문제가 생겨도 나머지 앱은 설치해요", settings.continueOnFailure, !busy, "continue_on_failure") { actions.updateSettings(settings.copy(continueOnFailure = it)) }
                SettingsSwitch("설치 후 임시 파일 자동 정리", "설치가 끝난 파일의 임시 복사본을 정리해요", settings.cleanupAfterInstall, !busy, "cleanup_after_install") { actions.updateSettings(settings.copy(cleanupAfterInstall = it)) }
                SettingsRow(Icons.Rounded.CleaningServices, "임시 파일 정리", formatBytes(state.cacheBytes), !busy, actions::clearCache)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSwitch("고급 모드", "개발자용 설치 옵션과 오류 로그를 표시해요", settings.advancedMode, !busy, "advanced_mode") { enabled ->
                    actions.updateSettings(if (enabled) settings.copy(advancedMode = true) else settings.copy(advancedMode = false, grantRuntimePermissions = false, bypassLowTargetSdkBlock = false))
                }
                if (settings.advancedMode) {
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Code, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("개발자용 설치 옵션", style = MaterialTheme.typography.titleMedium)
                        }
                        EngineCard(state.engine, busy, actions::selectEngine)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        SettingsSwitch(
                            "요청한 런타임 권한 모두 허용",
                            "앱이 요청한 카메라·마이크 등의 권한을 설치할 때 허용해요. ADB 연결이 필요해요.",
                            settings.grantRuntimePermissions, !busy, "grant_runtime_permissions",
                        ) { actions.updateSettings(settings.copy(grantRuntimePermissions = it)) }
                        if (settings.grantRuntimePermissions) InfoNotice("접근성·알림 접근·다른 앱 위에 표시는 포함되지 않아요. 해당 권한은 Android 설정에서 직접 허용해야 해요.")
                        SettingsSwitch(
                            "오래된 Android용 앱 설치 허용",
                            if (Build.VERSION.SDK_INT >= 34) "낮은 대상 SDK로 차단된 앱의 ADB 설치를 시도해요. 앱 실행 호환성은 달라질 수 있어요." else "Android 14 이상에서 사용할 수 있어요.",
                            settings.bypassLowTargetSdkBlock, !busy && Build.VERSION.SDK_INT >= 34, "bypass_low_target",
                        ) { actions.updateSettings(settings.copy(bypassLowTargetSdkBlock = it)) }
                        SettingsRow(Icons.Rounded.BugReport, "오류·작업 로그 보기", "설치 결과와 연결 상태를 확인하고 내보내요", onClick = { showDiagnostics = true })
                        Text("고급 모드를 끄면 설치 방식은 자동으로 돌아가고 고급 설치 옵션도 꺼져요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text("연결 및 앱 정보", style = MaterialTheme.typography.titleMedium)
                SettingsRow(Icons.Rounded.LinkOff, "기기 연결 종료", "무선 디버깅 설정은 유지돼요", !busy && state.connection.status == UiConnectionStatus.CONNECTED, actions::disconnect)
                SettingsRow(Icons.Rounded.KeyOff, "저장된 연결 지우기", "다음에 연결할 때 코드를 다시 입력해요", !busy && state.connection.paired) { forgetConfirm = true }
                SettingsRow(Icons.Rounded.Description, "오픈소스 안내", "사용한 라이브러리와 라이선스", onClick = actions::openLicenses)
                Text("선택한 파일과 설치 기록은 이 기기에 저장돼요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                PrimaryButton("닫기", onDismiss)
            }
        }
    }
    if (forgetConfirm) AlertDialog(
        onDismissRequest = { forgetConfirm = false },
        title = { Text("저장된 연결을 지울까요?") },
        text = { Text("이 앱에 저장된 인증 정보를 지워요. 기기 설정의 페어링 목록은 무선 디버깅 화면에서 정리할 수 있어요.") },
        confirmButton = { TextButton(onClick = { forgetConfirm = false; actions.forgetConnection() }) { Text("연결 지우기") } },
        dismissButton = { TextButton(onClick = { forgetConfirm = false }) { Text("취소") } },
    )
}

@Composable
private fun SettingsSwitch(title: String, detail: String, checked: Boolean, enabled: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .testTag(tag).heightIn(min = 56.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Suppress("DEPRECATION")
@Composable
private fun DiagnosticsContent(state: UiState, actions: UiActions, onBack: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val lines = remember(state.diagnostics) { state.diagnostics.lineSequence().toList() }
    Column(Modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * .85f).dp).padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "설정으로 돌아가기") }
            Text("오류·작업 로그", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        }
        Text("이 기기에 저장된 진단 정보예요. 내보낸 파일은 공유 전에 내용을 확인해 주세요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton(onClick = { clipboard.setText(AnnotatedString(state.diagnostics)); copied = true }, enabled = state.diagnostics.isNotBlank(), modifier = Modifier.weight(1f)) {
                Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(if (copied) "복사했어요" else "복사")
            }
            FilledTonalButton(onClick = actions::exportDiagnostics, enabled = state.diagnostics.isNotBlank(), modifier = Modifier.weight(1f).testTag("export_diagnostics")) {
                Icon(Icons.Rounded.FileDownload, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("파일로 저장")
            }
        }
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.weight(1f, fill = false).heightIn(min = 180.dp)) {
            SelectionContainer {
                LazyColumn(Modifier.fillMaxWidth().testTag("diagnostic_log"), contentPadding = PaddingValues(14.dp)) {
                    if (state.diagnostics.isBlank()) item { Text("아직 기록된 로그가 없어요.", style = MaterialTheme.typography.bodySmall) }
                    else items(lines) { line -> Text(line.ifBlank { " " }, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 18.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
        TextButton(onClick = { confirmClear = true }, enabled = !state.operationBusy() && state.diagnostics.isNotBlank(), modifier = Modifier.align(Alignment.End)) { Text("로그 지우기") }
    }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false }, title = { Text("진단 로그를 지울까요?") },
        text = { Text("설치 기록은 유지되고 진단 로그만 지워져요.") },
        confirmButton = { TextButton(onClick = { confirmClear = false; copied = false; actions.clearDiagnostics() }) { Text("로그 지우기") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("취소") } },
    )
}

@Composable
private fun InstallResultDialog(result: UiResult, actions: UiActions, needsPairing: Boolean, onConnection: () -> Unit) {
    val canRetryData = result.partial && !result.retryPackageId.isNullOrBlank()
    val canOpen = result.success && !result.partial && !result.packageName.isNullOrBlank()
    AlertDialog(
        onDismissRequest = actions::dismissResult,
        icon = { IconTile(when { result.partial -> Icons.Rounded.PendingActions; result.success -> Icons.Rounded.Check; else -> Icons.Rounded.ErrorOutline }, success = result.success && !result.partial, error = !result.success && !result.partial) },
        title = { Text(result.title, style = MaterialTheme.typography.headlineSmall) },
        text = { SelectionContainer { Text(result.detail, style = MaterialTheme.typography.bodyMedium) } },
        confirmButton = {
            TextButton(onClick = {
                actions.dismissResult()
                if (canRetryData && needsPairing) onConnection()
                else if (canRetryData) result.retryPackageId?.let(actions::retryData)
                else if (canOpen) result.packageName?.let(actions::openApp)
            }) { Text(when { canRetryData -> "추가 데이터 재시도"; canOpen -> "앱 열기"; else -> "확인" }) }
        },
        dismissButton = {
            if (canOpen || canRetryData) TextButton(onClick = actions::dismissResult) { Text(if (canRetryData) "나중에" else "닫기") }
        },
    )
}

@Composable
private fun AppCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(24.dp), content = content)
    }
}

@Composable
private fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, loading: Boolean = false, icon: ImageVector? = null) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp),
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 15.dp),
        colors = ButtonDefaults.buttonColors(
            disabledContainerColor = MaterialTheme.colorScheme.primaryContainer,
            disabledContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
    ) {
        if (loading) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = LocalContentColor.current); Spacer(Modifier.width(9.dp)) }
        else if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun WeakButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 50.dp),
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun IconTile(icon: ImageVector, success: Boolean = false, error: Boolean = false) {
    val fg = when { error -> MaterialTheme.colorScheme.error; success -> SuccessGreen; else -> MaterialTheme.colorScheme.primary }
    val bg = when { error -> MaterialTheme.colorScheme.errorContainer; success -> SuccessGreen.copy(alpha = .12f); else -> MaterialTheme.colorScheme.primaryContainer }
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(bg), contentAlignment = Alignment.Center) { Icon(icon, null, tint = fg, modifier = Modifier.size(25.dp)) }
}

@Composable
private fun SmallPill(text: String) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(8.dp)) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
    }
}

@Composable
private fun InfoNotice(text: String, warning: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (warning) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainer).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(if (warning) Icons.Rounded.ErrorOutline else Icons.Rounded.Info, null, Modifier.size(17.dp).padding(top = 1.dp), tint = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodySmall, color = if (warning) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun MetadataRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun SettingsRow(icon: ImageVector, title: String, detail: String, enabled: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(enabled = enabled, onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
}

private fun connectionTitle(status: UiConnectionStatus): String = when (status) {
    UiConnectionStatus.DISCONNECTED -> "아직 연결되지 않았어요"
    UiConnectionStatus.DISCOVERING -> "기기를 찾고 있어요"
    UiConnectionStatus.PAIRING -> "페어링하고 있어요"
    UiConnectionStatus.CONNECTING -> "기기에 연결하고 있어요"
    UiConnectionStatus.CONNECTED -> "이 기기에 연결됐어요"
    UiConnectionStatus.ERROR -> "연결을 확인해주세요"
}

private fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024L * 1024 -> String.format(Locale.getDefault(), "%.1f KB", bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> String.format(Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024))
    else -> String.format(Locale.getDefault(), "%.2f GB", bytes / (1024.0 * 1024 * 1024))
}

private fun formatDate(timestampMillis: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.KOREAN).format(Date(timestampMillis))

private fun UiState.operationBusy() = importing || progress != null || connection.status in listOf(UiConnectionStatus.PAIRING, UiConnectionStatus.CONNECTING)

private fun UiState.needsAdb() = packages.any { it.obbCount > 0 || it.pendingData } ||
    (settings.advancedMode && (engine == UiEngine.ADB || settings.grantRuntimePermissions || settings.bypassLowTargetSdkBlock))

private fun UiState.showConnectionSummary() = needsAdb() || connection.paired || connection.status == UiConnectionStatus.CONNECTED

private fun UiConnection.needsPairing() = status != UiConnectionStatus.CONNECTED && !paired

private fun permissionTitle(permission: String): String = when (permission.substringAfterLast('.')) {
    "CAMERA" -> "카메라"
    "RECORD_AUDIO" -> "마이크"
    "ACCESS_FINE_LOCATION" -> "정확한 위치"
    "ACCESS_COARSE_LOCATION" -> "대략적인 위치"
    "ACCESS_BACKGROUND_LOCATION" -> "백그라운드 위치"
    "READ_CONTACTS" -> "연락처 읽기"
    "WRITE_CONTACTS" -> "연락처 변경"
    "READ_CALENDAR" -> "캘린더 읽기"
    "WRITE_CALENDAR" -> "캘린더 변경"
    "READ_MEDIA_IMAGES" -> "사진 읽기"
    "READ_MEDIA_VIDEO" -> "동영상 읽기"
    "READ_MEDIA_AUDIO" -> "음악·오디오 읽기"
    "READ_MEDIA_VISUAL_USER_SELECTED" -> "선택한 사진·동영상 읽기"
    "READ_EXTERNAL_STORAGE" -> "저장된 파일 읽기"
    "WRITE_EXTERNAL_STORAGE" -> "저장된 파일 변경"
    "POST_NOTIFICATIONS" -> "알림 표시"
    "BLUETOOTH_CONNECT" -> "블루투스 기기 연결"
    "BLUETOOTH_SCAN" -> "주변 블루투스 기기 검색"
    "NEARBY_WIFI_DEVICES" -> "주변 Wi-Fi 기기"
    "READ_PHONE_STATE" -> "휴대전화 상태 읽기"
    "CALL_PHONE" -> "전화 걸기"
    "READ_CALL_LOG" -> "통화 기록 읽기"
    "READ_SMS" -> "문자 메시지 읽기"
    "SEND_SMS" -> "문자 메시지 보내기"
    "BODY_SENSORS" -> "신체 센서"
    "ACTIVITY_RECOGNITION" -> "신체 활동"
    "SYSTEM_ALERT_WINDOW" -> "다른 앱 위에 표시"
    "MANAGE_EXTERNAL_STORAGE" -> "모든 파일 접근"
    "REQUEST_INSTALL_PACKAGES" -> "앱 설치 요청"
    "INTERNET" -> "인터넷 연결"
    "ACCESS_NETWORK_STATE" -> "네트워크 상태 확인"
    "ACCESS_WIFI_STATE" -> "Wi-Fi 상태 확인"
    "WAKE_LOCK" -> "작업 중 기기 절전 방지"
    "FOREGROUND_SERVICE" -> "백그라운드 작업 알림"
    "VIBRATE" -> "진동"
    else -> permission.substringAfterLast('.').lowercase(Locale.ROOT).replace('_', ' ')
}

private fun formatFingerprints(value: String) = value.lines().filter(String::isNotBlank).joinToString("\n\n") { line ->
    val hex = line.filter { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
    if (hex.length == 64) hex.uppercase(Locale.ROOT).chunked(2).joinToString(":") else line
}
