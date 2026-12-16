package ie.receiptrelief.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ie.receiptrelief.core.Relief

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: MainViewModel) {
    val profile by vm.profile.collectAsState()
    val year by vm.year.collectAsState()
    val busy by vm.busy.collectAsState()
    var exportYear by remember { mutableIntStateOf(year) }
    var lock by remember { mutableStateOf(vm.appLockEnabled) }
    val context = LocalContext.current
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri != null) vm.export(exportYear, uri)
    }
    BackHandler { vm.go(Screen.HOME) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings and export") },
                navigationIcon = { IconButton(onClick = { vm.go(Screen.HOME) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Export for Revenue", style = MaterialTheme.typography.titleMedium)
            Text(
                "Creates a ZIP with every receipt photo (under 2 MB each, ready for the Receipts Tracker in myAccount), a spreadsheet, and a summary PDF. You choose where it is saved.",
                style = MaterialTheme.typography.bodySmall,
            )
            Picker("Tax year", exportYear, vm.years, { it.toString() }) { exportYear = it }
            Button(onClick = { exportLauncher.launch("receipt-relief-$exportYear.zip") }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (busy) "Exporting…" else "Export $exportYear")
            }
            TextButton(onClick = {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.ros.ie/myaccount-web/sign_in.html")))
            }) { Text("Open Revenue myAccount") }

            HorizontalDivider()
            Text("Your tax details (for the estimate)", style = MaterialTheme.typography.titleMedium)
            Picker("Your top tax rate", profile.marginalRatePercent, listOf(20, 40), { "$it%" }) {
                vm.updateProfile(profile.copy(marginalRatePercent = it))
            }
            SwitchRow("Married / civil partners, jointly assessed", profile.jointlyAssessed) {
                vm.updateProfile(profile.copy(jointlyAssessed = it))
            }
            SwitchRow("Tuition fees are for a full-time course", profile.tuitionFullTime) {
                vm.updateProfile(profile.copy(tuitionFullTime = it))
            }
            var days by remember(year) { mutableStateOf(profile.remoteDaysByYear[year]?.toString() ?: "") }
            OutlinedTextField(
                days,
                { v ->
                    days = v.filter(Char::isDigit).take(3)
                    val n = days.toIntOrNull() ?: 0
                    vm.updateProfile(profile.copy(remoteDaysByYear = profile.remoteDaysByYear + (year to n.coerceAtMost(366))))
                },
                label = { Text("Days worked from home in $year") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )

            HorizontalDivider()
            Text("Security", style = MaterialTheme.typography.titleMedium)
            SwitchRow("Lock with fingerprint or PIN", lock) { lock = it; vm.appLockEnabled = it }
            Text(
                "Everything is encrypted and stays on this phone. The app has no internet access and is excluded from Google backups, so export a ZIP now and then to keep a copy somewhere safe.",
                style = MaterialTheme.typography.bodySmall,
            )

            HorizontalDivider()
            Text("Revenue's rules", style = MaterialTheme.typography.titleMedium)
            Relief.entries.filter { it != Relief.OTHER }.forEach { r ->
                TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.revenueUrl))) }) { Text(r.label) }
            }
            Text(
                "This app gives estimates, not tax advice. Keep receipts for six years.",
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
