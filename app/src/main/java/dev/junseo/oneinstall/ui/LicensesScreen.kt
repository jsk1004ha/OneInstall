package dev.junseo.oneinstall.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Native, selectable, lazy-rendered notices view, usable from a private Activity. */
@Composable
fun OneInstallLicenses(text: String, onBack: () -> Unit) {
    OneInstallTheme {
        BackHandler(onBack = onBack)
        val paragraphs = remember(text) {
            // Bound a single paragraph too, since an upstream notice may have no blank lines.
            text.replace("\r\n", "\n").split(Regex("\n[ \t]*\n"))
                .filter(String::isNotBlank).flatMap { it.chunked(8_000) }
        }
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                Surface(color = MaterialTheme.colorScheme.surface) {
                    Row(
                        Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 64.dp).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "뒤로") }
                        Spacer(Modifier.width(6.dp))
                        Text("오픈소스 안내", style = MaterialTheme.typography.titleLarge)
                    }
                }
            },
        ) { insets ->
            Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets), contentAlignment = Alignment.TopCenter) {
                SelectionContainer {
                    LazyColumn(
                        modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
                        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        itemsIndexed(paragraphs, key = { index, _ -> index }) { _, paragraph ->
                            Text(
                                text = paragraph,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                lineHeight = 21.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                softWrap = true,
                            )
                        }
                    }
                }
            }
        }
    }
}
