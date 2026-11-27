package dev.junseo.oneinstall

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import dev.junseo.oneinstall.ui.OneInstallLicenses
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LicenseActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val text by produceState("안내를 불러오고 있어요.") {
                value = withContext(Dispatchers.IO) { assets.open("NOTICE.txt").bufferedReader().use { it.readText() } }
            }
            OneInstallLicenses(text, onBack = ::finish)
        }
    }
}
