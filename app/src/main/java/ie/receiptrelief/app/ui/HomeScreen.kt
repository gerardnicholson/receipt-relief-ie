package ie.receiptrelief.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ie.receiptrelief.app.data.ReceiptEntity
import ie.receiptrelief.core.Deadlines
import ie.receiptrelief.core.formatEuro
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(vm: MainViewModel, onScan: () -> Unit, onPickFile: () -> Unit) {
    val summary by vm.summary.collectAsState()
    val year by vm.year.collectAsState()
    val tab by vm.tab.collectAsState()
    val all by vm.receipts.collectAsState()
    val message by vm.message.collectAsState()
    val busy by vm.busy.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); vm.clearMessage() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Receipt Relief") },
                actions = { IconButton(onClick = { vm.go(Screen.SETTINGS) }) { Icon(Icons.Default.Settings, "Settings and export") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallFloatingActionButton(onClick = vm::newManual) { Icon(Icons.Default.Add, "Add without a photo") }
                SmallFloatingActionButton(onClick = onPickFile) { Icon(Icons.Default.UploadFile, "Import a PDF or image") }
                ExtendedFloatingActionButton(
                    onClick = { if (!busy) onScan() },
                    icon = { Icon(Icons.Default.CameraAlt, null) },
                    text = { Text(if (busy) "Reading…" else "Scan receipt") },
                )
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            TabRow(selectedTabIndex = tab.ordinal) {
                Tab(selected = tab == HomeTab.TAX, onClick = { vm.selectTab(HomeTab.TAX) }, text = { Text("Tax receipts") })
                Tab(selected = tab == HomeTab.RECORDS, onClick = { vm.selectTab(HomeTab.RECORDS) }, text = { Text("Health records") })
            }
            if (tab == HomeTab.TAX) {
                TaxList(vm, summary, year)
            } else {
                RecordsList(all.filter { it.isHealthRecord }, vm::edit)
            }
        }
    }
}

@Composable
private fun TaxList(vm: MainViewModel, summary: YearSummary, year: Int) {
    val today = LocalDate.now()
    LazyColumn(contentPadding = PaddingValues(bottom = 200.dp)) {
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(vm.years) { y ->
                    FilterChip(selected = y == year, onClick = { vm.selectYear(y) }, label = { Text(y.toString()) })
                }
            }
        }
        if (year == Deadlines.oldestOpenYear(today)) {
            item {
                Card(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Text(
                        "Last chance: $year can only be claimed until 31 December ${Deadlines.claimDeadline(year).year} " +
                            "(${Deadlines.daysLeftForOldest(today)} days left).",
                        Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth().padding(16.dp)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Estimated refund for $year", style = MaterialTheme.typography.titleSmall)
                    Text(formatEuro(summary.estimatedRefundCents), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    if (summary.totals.isEmpty()) {
                        Text("No receipts for $year yet. Tap Scan receipt to add one.", style = MaterialTheme.typography.bodyMedium)
                    }
                    summary.totals.forEach { t ->
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(t.relief.label, fontWeight = FontWeight.SemiBold)
                            Text(formatEuro(t.estimatedRefundCents))
                        }
                        Text("Spent ${formatEuro(t.spentCents)} · ${t.note}", style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Estimate only. Refunds can't exceed the income tax you paid that year.",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
        items(summary.receipts, key = { it.id }) { r -> ReceiptRow(r) { vm.edit(r) } }
    }
}

@Composable
private fun RecordsList(records: List<ReceiptEntity>, onClick: (ReceiptEntity) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(bottom = 200.dp)) {
        item {
            Text(
                "Prescriptions, test results, vaccination records and letters. Stored encrypted on this phone; not counted in any tax total.",
                Modifier.padding(16.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (records.isEmpty()) item { Text("Nothing here yet.", Modifier.padding(16.dp)) }
        items(records, key = { it.id }) { r -> ReceiptRow(r) { onClick(r) } }
    }
}

@Composable
private fun ReceiptRow(r: ReceiptEntity, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(r.provider, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = buildString {
                append(r.date.format(MainViewModel.DATE_FMT))
                if (!r.isHealthRecord) append(" · ").append(r.relief.label)
                if (r.forWhom != ie.receiptrelief.core.Person.SELF) append(" · for ").append(r.forWhom.label.lowercase())
            }
            Text(sub, style = MaterialTheme.typography.bodySmall)
        }
        if (!r.isHealthRecord || r.amountCents > 0) Text(formatEuro(r.amountCents - r.reimbursedCents))
    }
    HorizontalDivider()
}
