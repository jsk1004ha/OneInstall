package dev.junseo.oneinstall.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        inspectedPackage?.let { pkg -> PackageSheet(pkg, onDismiss = { inspectedPackage = null }) }
        state.result?.let { InstallResultDialog(it, actions) }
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
                    if (state.packages.isNotEmpty()) PackageSelectionCard(state, actions, onInspect)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    ConnectionSummary(state.connection, onConnection)
                    EngineCard(state.engine, busy, actions::selectEngine)
                    PrivacyFootnote()
                }
            }
        } else {
            PickFileCard(state.importing, busy, actions::pickFiles)
            state.progress?.let { ProgressCard(it, actions::cancel) }
            if (state.packages.isNotEmpty()) PackageSelectionCard(state, actions, onInspect)
            ConnectionSummary(state.connection, onConnection)
            EngineCard(state.engine, busy, actions::selectEngine)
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
            text = if (importing) "파일을 확인하고 있어요" else "APK 파일 선택",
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
private fun EngineCard(engine: UiEngine, disabled: Boolean, onChange: (UiEngine) -> Unit) {
    AppCard {
        Text("설치 방식", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(4.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            EngineOption("일반 설치", Icons.Rounded.PhoneAndroid, engine == UiEngine.SYSTEM, !disabled, Modifier.weight(1f)) { onChange(UiEngine.SYSTEM) }
            EngineOption("ADB 설치", Icons.Rounded.Bolt, engine == UiEngine.ADB, !disabled, Modifier.weight(1f)) { onChange(UiEngine.ADB) }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            if (engine == UiEngine.SYSTEM) "Android 설치 화면에서 확인 후 설치해요." else "연결한 기기의 ADB로 파일을 전송해 설치해요.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EngineOption(text: String, icon: ImageVector, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        modifier = modifier.clip(RoundedCornerShape(12.dp)).selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick).testTag(if (text == "ADB 설치") "engine_adb" else "engine_system"),
        color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
        shape = RoundedCornerShape(12.dp),
        shadowElevation = if (selected) 1.dp else 0.dp,
    ) {
        Row(Modifier.heightIn(min = 50.dp).padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Icon(icon, null, modifier = Modifier.size(20.dp), tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(6.dp))
            Text(text, style = MaterialTheme.typography.titleSmall, color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun PackageSelectionCard(state: UiState, actions: UiActions, onInspect: (UiPackage) -> Unit) {
    val busy = state.operationBusy()
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("설치할 앱", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            SmallPill("${state.packages.size}개")
        }
        Spacer(Modifier.height(12.dp))
        state.packages.forEachIndexed { index, pkg ->
            if (index > 0) HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { onInspect(pkg) }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PackageIcon(pkg)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(pkg.label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${pkg.versionName.ifBlank { "버전 미확인" }} · ${formatBytes(pkg.sizeBytes)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (pkg.splitCount > 1) Text("분할 APK ${pkg.splitCount}개", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
                IconButton(onClick = { actions.removePackage(pkg.id) }, enabled = !busy) {
                    Icon(Icons.Rounded.Close, "${pkg.label} 선택 해제", modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (pkg.warnings.isNotEmpty()) {
                InfoNotice(pkg.warnings.first(), warning = true)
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
    val needsConnection = state.engine == UiEngine.ADB && state.connection.status != UiConnectionStatus.CONNECTED && !state.connection.paired
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 4.dp) {
        Box(Modifier.fillMaxWidth().then(if (wide) Modifier.navigationBarsPadding() else Modifier).padding(horizontal = 24.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                if (!busy) {
                    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${state.packages.size}개 앱", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(formatBytes(state.packages.sumOf { it.sizeBytes }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                PrimaryButton(
                    text = when { state.importing -> "파일 확인 중"; state.progress != null -> "설치 진행 중"; busy -> "기기에 연결 중"; needsConnection -> "ADB 연결하고 설치"; else -> "${state.packages.size}개 앱 설치하기" },
                    onClick = if (needsConnection) onConnection else actions::install,
                    enabled = !busy,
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
            Text("Shizuku 없이, 이 기기에서 바로 연결해요.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    Column(
        Modifier.widthIn(max = 900.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = if (wide) 36.dp else 20.dp).padding(top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("설치 기록", style = MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.height(6.dp))
                Text("이 기기에서 진행한 설치를 확인해요.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (history.isNotEmpty()) IconButton(onClick = { confirmClear = true }) { Icon(Icons.Rounded.DeleteOutline, "설치 기록 지우기", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (history.isEmpty()) {
            AppCard {
                Column(Modifier.fillMaxWidth().padding(vertical = 34.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(84.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.History, null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.height(24.dp))
                    Text("아직 설치한 앱이 없어요", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    Text("첫 번째 앱을 설치하면 여기에 남아요.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(24.dp))
                    WeakButton("파일 선택하기", onPick, modifier = Modifier.widthIn(max = 260.dp))
                }
            }
        } else {
            AppCard {
                history.forEachIndexed { index, item ->
                    if (index > 0) HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f))
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { selected = item }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        IconTile(if (item.success) Icons.Rounded.Check else Icons.Rounded.ErrorOutline, success = item.success, error = !item.success)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.label, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${item.versionName} · ${if (item.engine == UiEngine.ADB) "ADB" else "일반 설치"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(formatDate(item.timestampMillis), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(if (item.success) "완료" else "실패", style = MaterialTheme.typography.labelMedium, color = if (item.success) SuccessGreen else MaterialTheme.colorScheme.error)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PackageSheet(pkg: UiPackage, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PackageIcon(pkg)
                Column(Modifier.weight(1f)) {
                    Text(pkg.label, style = MaterialTheme.typography.headlineSmall)
                    SelectionContainer { Text(pkg.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            MetadataRow("버전", pkg.versionName.ifBlank { "확인할 수 없음" })
            MetadataRow("파일 크기", formatBytes(pkg.sizeBytes))
            MetadataRow("APK 수", "${pkg.splitCount}개")
            MetadataRow("최소 Android API", pkg.minSdk.toString())
            if (pkg.targetSdk > 0) MetadataRow("대상 Android API", pkg.targetSdk.toString())
            pkg.warnings.forEach { InfoNotice(it, warning = true) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("요청하는 권한", style = MaterialTheme.typography.titleMedium)
            if (pkg.permissions.isEmpty()) Text("표시할 요청 권한이 없어요.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else SelectionContainer { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { pkg.permissions.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } } }
            if (pkg.certificateSha256.isNotBlank()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text("서명 인증서 SHA-256", style = MaterialTheme.typography.titleMedium)
                SelectionContainer { Text(formatFingerprints(pkg.certificateSha256), fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                Text("서명 지문은 앱의 출처를 비교하는 정보예요. 안전성을 보증하지는 않아요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            PrimaryButton("확인", onDismiss)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsSheet(state: UiState, actions: UiActions, onDismiss: () -> Unit) {
    var forgetConfirm by remember { mutableStateOf(false) }
    val busy = state.operationBusy()
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text("설정", style = MaterialTheme.typography.headlineMedium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppMark(44)
                Column { Text("OneInstall", style = MaterialTheme.typography.titleMedium); Text(state.versionName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            SettingsRow(Icons.Rounded.CleaningServices, "임시 파일 정리", formatBytes(state.cacheBytes), !busy, actions::clearCache)
            SettingsRow(Icons.Rounded.LinkOff, "ADB 연결 종료", "기기의 무선 디버깅 설정은 유지돼요", !busy && state.connection.status == UiConnectionStatus.CONNECTED, actions::disconnect)
            SettingsRow(Icons.Rounded.KeyOff, "저장된 연결 지우기", "다음에 연결할 때 코드를 다시 입력해요", !busy && state.connection.paired) { forgetConfirm = true }
            SettingsRow(Icons.Rounded.Description, "오픈소스 안내", "사용한 라이브러리와 라이선스", onClick = actions::openLicenses)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("파일과 설치 기록은 이 기기에 저장돼요. 회원가입이나 별도 서버 없이 사용할 수 있어요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Android가 요청하는 설치 확인과 보안 정책은 그대로 적용돼요.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            PrimaryButton("닫기", onDismiss)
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
private fun InstallResultDialog(result: UiResult, actions: UiActions) {
    AlertDialog(
        onDismissRequest = actions::dismissResult,
        icon = { IconTile(if (result.success) Icons.Rounded.Check else Icons.Rounded.ErrorOutline, success = result.success, error = !result.success) },
        title = { Text(result.title, style = MaterialTheme.typography.headlineSmall) },
        text = { SelectionContainer { Text(result.detail, style = MaterialTheme.typography.bodyMedium) } },
        confirmButton = {
            TextButton(onClick = {
                if (result.success && !result.packageName.isNullOrBlank()) actions.openApp(result.packageName)
                actions.dismissResult()
            }) { Text(if (result.success && !result.packageName.isNullOrBlank()) "앱 열기" else "확인") }
        },
        dismissButton = {
            if (result.success && !result.packageName.isNullOrBlank()) TextButton(onClick = actions::dismissResult) { Text("닫기") }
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

private fun formatFingerprints(value: String) = value.lines().filter(String::isNotBlank).joinToString("\n\n") { line ->
    val hex = line.filter { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
    if (hex.length == 64) hex.uppercase(Locale.ROOT).chunked(2).joinToString(":") else line
}
