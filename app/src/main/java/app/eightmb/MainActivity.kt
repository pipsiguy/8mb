package app.eightmb

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.eightmb.ui.CompressingScreen
import app.eightmb.ui.DoneScreen
import app.eightmb.ui.ErrorScreen
import app.eightmb.ui.HomeScreen
import app.eightmb.ui.PreparingScreen
import app.eightmb.ui.theme.EightMBTheme
import app.eightmb.vm.CompressViewModel
import app.eightmb.vm.UiState

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            EightMBTheme {
                val vm: CompressViewModel = viewModel()
                val snackbar = remember { SnackbarHostState() }
                handleIncomingIntent(intent, vm)
                Scaffold(
                    snackbarHost = { SnackbarHost(snackbar) },
                ) { padding ->
                    Box(Modifier.fillMaxSize()) {
                        val _unused = padding
                        Root(vm = vm, snackbar = snackbar)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    companion object {
        fun handleIncomingIntent(intent: Intent?, vm: CompressViewModel) {
            if (intent == null) return
            val uri: Uri? = when (intent.action) {
                Intent.ACTION_VIEW -> intent.data
                Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(
                    intent, Intent.EXTRA_STREAM, Uri::class.java
                )
                else -> null
            }
            if (uri != null && intent.getBooleanExtra("consumed", false).not()) {
                intent.putExtra("consumed", true)
                vm.start(uri)
            }
        }
    }
}

@Composable
private fun Root(vm: CompressViewModel, snackbar: SnackbarHostState) {
    val state by vm.state.collectAsStateWithLifecycle()
    when (val s = state) {
        UiState.Idle -> HomeScreen(vm)
        is UiState.Preparing -> PreparingScreen()
        is UiState.Compressing -> CompressingScreen(s, onCancel = vm::cancel)
        is UiState.Done -> DoneScreen(s, vm, snackbar)
        is UiState.Error -> ErrorScreen(s.message, onRetry = vm::backToIdle)
    }
}
