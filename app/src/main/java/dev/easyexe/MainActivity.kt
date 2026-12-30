package dev.easyexe

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.easyexe.ui.EasyExeApp
import dev.easyexe.ui.MainViewModel
import dev.easyexe.util.HomeShortcuts

class MainActivity : ComponentActivity() {
    private val model by viewModels<MainViewModel> {
        viewModelFactory { initializer { MainViewModel(application) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            val picker = rememberLauncherForActivityResult(OpenDocument()) { uri ->
                uri?.let(model::importFile)
            }
            LaunchedEffect(model) {
                model.messages.collect {
                    Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show()
                }
            }
            EasyExeApp(state, model) {
                try {
                    // Os provedores usam diferentes tipos MIME para .exe e .msi.
                    picker.launch(arrayOf("*/*"))
                } catch (_: ActivityNotFoundException) {
                    model.report("Seletor de documentos indisponível.", error = true)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        intent.getStringExtra(HomeShortcuts.TARGET_ID)?.let(model::openShortcut)
    }
}
