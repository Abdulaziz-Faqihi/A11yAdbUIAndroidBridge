package net.tecwindow.a11yadbui.bridge

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import net.tecwindow.a11yadbui.bridge.service.BridgeService
import net.tecwindow.a11yadbui.bridge.service.BridgeState
import net.tecwindow.a11yadbui.bridge.service.BridgeStatus
import net.tecwindow.a11yadbui.bridge.ui.theme.A11yAdbUIAndroidBridgeTheme

class MainActivity : ComponentActivity() {

    // The bridge works without this permission; only its notification stays hidden.
    private val requestNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        enableEdgeToEdge()
        setContent {
            val state by BridgeStatus.state.collectAsState()
            A11yAdbUIAndroidBridgeTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    BridgeStatusScreen(
                        state = state,
                        onStart = { BridgeService.start(this) },
                        onStop = { BridgeService.stop(this) },
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Not only in onCreate: the desktop client restarts the bridge by launching this activity.
        BridgeService.start(this)
    }
}

@Composable
fun BridgeStatusScreen(
    state: BridgeState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            text = when (state) {
                BridgeState.Running -> stringResource(R.string.status_running)
                BridgeState.Stopped -> stringResource(R.string.status_stopped)
                is BridgeState.Failed -> stringResource(R.string.status_failed, state.reason)
            },
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            // Screen readers announce the status when it changes.
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        )
        if (state == BridgeState.Running) {
            Button(onClick = onStop) { Text(stringResource(R.string.action_stop)) }
        } else {
            Button(onClick = onStart) { Text(stringResource(R.string.action_start)) }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun BridgeStatusScreenPreview() {
    A11yAdbUIAndroidBridgeTheme {
        BridgeStatusScreen(state = BridgeState.Running, onStart = {}, onStop = {})
    }
}
