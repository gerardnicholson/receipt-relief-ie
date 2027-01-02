package ie.receiptrelief.app

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import ie.receiptrelief.app.ui.EditScreen
import ie.receiptrelief.app.ui.HomeScreen
import ie.receiptrelief.app.ui.MainViewModel
import ie.receiptrelief.app.ui.Screen
import ie.receiptrelief.app.ui.SettingsScreen

class MainActivity : FragmentActivity() {

    private val unlocked = mutableStateOf(false)
    private var backgroundedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep receipts out of screenshots and the recent-apps preview.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        val settings = (application as ReceiptApp).container.settings
        unlocked.value = !settings.appLockEnabled || !canLock()

        setContent {
            AppTheme {
                Surface(Modifier.fillMaxSize()) {
                    if (unlocked.value) App() else LockScreen(::authenticate)
                }
            }
        }
        if (!unlocked.value) authenticate()
    }

    override fun onStop() {
        super.onStop()
        backgroundedAt = System.currentTimeMillis()
    }

    override fun onStart() {
        super.onStart()
        val settings = (application as ReceiptApp).container.settings
        // Re-lock after 2 minutes in the background.
        if (backgroundedAt != 0L && settings.appLockEnabled && canLock() &&
            System.currentTimeMillis() - backgroundedAt > 120_000
        ) {
            unlocked.value = false
            authenticate()
        }
    }

    private fun canLock(): Boolean =
        BiometricManager.from(this).canAuthenticate(BIOMETRIC_WEAK or DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS

    private fun authenticate() {
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    unlocked.value = true
                }
            },
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Receipt Relief")
                .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
                .build(),
        )
    }

    @Composable
    private fun App() {
        val vm: MainViewModel = viewModel()
        val screen by vm.screen.collectAsState()

        val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        LaunchedEffect(Unit) {
            if (Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
            val result = GmsDocumentScanningResult.fromActivityResultIntent(res.data)
            val uris = result?.pages?.map { it.imageUri }.orEmpty()
            if (uris.isNotEmpty()) vm.onScanned(uris)
        }
        val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) vm.onFilePicked(uri)
        }

        val scanner = GmsDocumentScanning.getClient(
            GmsDocumentScannerOptions.Builder()
                .setGalleryImportAllowed(true)
                .setPageLimit(5)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                // Crop and turn only. The fuller modes clean up the photo, which can wipe out faint print.
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_BASE)
                .build(),
        )
        val startScan = {
            scanner.getStartScanIntent(this@MainActivity)
                .addOnSuccessListener { sender -> scanLauncher.launch(IntentSenderRequest.Builder(sender).build()) }
                .addOnFailureListener { fileLauncher.launch(arrayOf("image/*", "application/pdf")) }
            Unit
        }

        when (screen) {
            Screen.HOME -> HomeScreen(vm, onScan = startScan, onPickFile = { fileLauncher.launch(arrayOf("image/*", "application/pdf")) })
            Screen.EDIT -> EditScreen(vm)
            Screen.SETTINGS -> SettingsScreen(vm)
        }
    }
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Receipt Relief is locked", style = MaterialTheme.typography.titleLarge)
        Button(onClick = onUnlock) { Text("Unlock") }
    }
}

@Composable
private fun AppTheme(content: @Composable () -> Unit) {
    val green = Color(0xFF1B7F4B)
    val scheme = if (isSystemInDarkTheme()) {
        darkColorScheme(primary = Color(0xFF7FD6A4))
    } else {
        lightColorScheme(primary = green, secondary = Color(0xFF2E6A4A))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
