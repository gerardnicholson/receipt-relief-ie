package ie.receiptrelief.app.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ie.receiptrelief.core.Person
import ie.receiptrelief.core.Relief
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditScreen(vm: MainViewModel) {
    val draft by vm.draft.collectAsState()
    val d = draft ?: return
    val busy by vm.busy.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pickDate by remember { mutableStateOf(false) }
    BackHandler { vm.discardDraft() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (d.isNew) "Check the details" else "Edit") },
                navigationIcon = { IconButton(onClick = vm::discardDraft) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    if (!d.isNew) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, "Delete") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (d.imageFiles.isNotEmpty()) Thumbnails(vm, d.imageFiles)
            if (d.imageFiles.isNotEmpty() && !d.isNew) {
                OutlinedButton(onClick = vm::readAgain, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text(if (busy) "Reading the photo…" else "Read photo again")
                }
            }
            if (d.autoFilled) {
                Text(
                    if (d.readFailed) "Something went wrong reading the photo. Please fill in the details."
                    else "Filled in from the photo. Please check each field.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (d.readFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Health record only (not a tax expense)", Modifier.weight(1f))
                Switch(checked = d.isHealthRecord, onCheckedChange = { v -> vm.updateDraft { it.copy(isHealthRecord = v) } })
            }
            OutlinedTextField(
                d.provider, { v -> vm.updateDraft { it.copy(provider = v) } },
                label = { Text(if (d.isHealthRecord) "Title or provider" else "Paid to (shop, doctor, landlord…)") },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
            OutlinedTextField(
                d.date, { v -> vm.updateDraft { it.copy(date = v) } },
                label = { Text("Date (dd/mm/yyyy)") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                supportingText = notRead(d.autoFilled && d.date.isBlank(), "date"),
                trailingIcon = { IconButton(onClick = { pickDate = true }) { Icon(Icons.Default.DateRange, "Pick a date") } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
            if (!d.isHealthRecord) {
                OutlinedTextField(
                    d.amount, { v -> vm.updateDraft { it.copy(amount = v) } },
                    label = { Text("Amount paid (€)") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    supportingText = notRead(d.autoFilled && d.amount.isBlank(), "total"),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Picker("Relief", d.relief, Relief.entries, { it.label }) { v -> vm.updateDraft { it.copy(relief = v) } }
                if (d.relief == Relief.DENTAL_NON_ROUTINE) {
                    Text("Keep the Med 2 form your dentist gives you; scan it here.", style = MaterialTheme.typography.bodySmall)
                }
                if (d.relief in setOf(Relief.HEALTH, Relief.DENTAL_NON_ROUTINE, Relief.NURSING_HOME)) {
                    OutlinedTextField(
                        d.reimbursed, { v -> vm.updateDraft { it.copy(reimbursed = v) } },
                        label = { Text("Refunded by health insurer (€, optional)") }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                }
                Picker("Paid by", d.paidBy, Person.entries, { it.label }) { v -> vm.updateDraft { it.copy(paidBy = v) } }
            }
            Picker("For", d.forWhom, Person.entries, { it.label }) { v -> vm.updateDraft { it.copy(forWhom = v) } }
            OutlinedTextField(
                d.notes, { v -> vm.updateDraft { it.copy(notes = v) } },
                label = { Text(if (d.relief == Relief.RENT) "Notes (landlord's RTB number)" else "Notes") },
                modifier = Modifier.fillMaxWidth(), minLines = 2,
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = vm::discardDraft, Modifier.weight(1f)) { Text("Cancel") }
                Button(onClick = { error = vm.saveDraft() }, Modifier.weight(1f)) { Text("Save") }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (pickDate) {
        val utcDay = MainViewModel.parseDate(d.date) ?: LocalDate.now()
        val state = rememberDatePickerState(initialSelectedDateMillis = utcDay.toEpochDay() * DAY_MS)
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickDate = false
                    state.selectedDateMillis?.let { ms ->
                        val picked = LocalDate.ofEpochDay(Math.floorDiv(ms, DAY_MS)).format(MainViewModel.DATE_FMT)
                        vm.updateDraft { it.copy(date = picked) }
                    }
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this item?") },
            text = { Text("The photo and details are removed from this phone and can't be recovered.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteDraftReceipt() }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep") } },
        )
    }
}

private const val DAY_MS = 86_400_000L

/** A note under a field the app couldn't fill in from the photo. */
private fun notRead(show: Boolean, what: String): (@Composable () -> Unit)? =
    if (show) { { Text("Couldn't read the $what. Please add it.") } } else null

@Composable
private fun Thumbnails(vm: MainViewModel, files: List<String>) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(0.dp)) {
        items(files) { f ->
            var bmp by remember(f) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(f) { bmp = vm.repo.loadBitmap(f, 1200) }
            Box(Modifier.width(if (files.size == 1) 320.dp else 220.dp).heightIn(max = 360.dp)) {
                bmp?.let {
                    Image(it.asImageBitmap(), "Receipt photo", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
fun <T> Picker(label: String, value: T, options: List<T>, text: (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$label: ${text(value)}", Modifier.weight(1f))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o ->
                DropdownMenuItem(text = { Text(text(o)) }, onClick = { open = false; onPick(o) })
            }
        }
    }
}
