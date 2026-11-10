package app.eightmb

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.eightmb.ui.AppTheme
import app.eightmb.ui.DoneScreen
import app.eightmb.ui.FailedScreen
import app.eightmb.ui.HomeScreen
import app.eightmb.ui.WorkingScreen
import java.io.File

class MainActivity : ComponentActivity() {
    private val vm: CompressViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Only on a fresh launch: a rotated or restored activity still carries
        // the old intent and must not start the same video again.
        if (savedInstanceState == null) handle(intent)

        setContent {
            AppTheme {
                val ui by vm.ui.collectAsStateWithLifecycle()
                val target by vm.target.collectAsStateWithLifecycle()
                val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                    if (uri != null) vm.start(uri)
                }

                // Back from a result goes home; back while working just hides
                // the app and lets the compression carry on.
                BackHandler(enabled = ui !is Ui.Home) {
                    if (ui is Ui.Working) moveTaskToBack(true) else vm.home()
                }

                when (val state = ui) {
                    Ui.Home -> HomeScreen(
                        target = target,
                        onTarget = vm::setTarget,
                        onPick = {
                            picker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        },
                    )
                    is Ui.Working -> WorkingScreen(state, onCancel = vm::cancel)
                    is Ui.Done -> DoneScreen(
                        state = state,
                        onShare = { share(this, state.file, state.mime) },
                        onSave = vm::save,
                        onNew = vm::home,
                    )
                    is Ui.Failed -> FailedScreen(state, onBack = vm::home)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    /** A video shared to us, or opened with us, starts compressing straight away. */
    private fun handle(intent: Intent?) {
        val uri: Uri? = when (intent?.action) {
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }
        if (uri != null) vm.start(uri)
    }
}

private fun share(context: Context, file: File, mime: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType(mime)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // The clip is what lets the share sheet itself read the file for its preview.
    send.clipData = ClipData.newRawUri(null, uri)
    context.startActivity(Intent.createChooser(send, null))
}
