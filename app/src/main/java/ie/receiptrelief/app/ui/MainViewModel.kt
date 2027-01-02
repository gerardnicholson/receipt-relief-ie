package ie.receiptrelief.app.ui

import ie.receiptrelief.app.data.taxYear
import ie.receiptrelief.app.data.toExpense
import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ie.receiptrelief.app.ReceiptApp
import ie.receiptrelief.app.data.ReceiptEntity
import ie.receiptrelief.app.scan.ImportedPages
import ie.receiptrelief.core.Deadlines
import ie.receiptrelief.core.Person
import ie.receiptrelief.core.ReceiptParser
import ie.receiptrelief.core.Relief
import ie.receiptrelief.core.ReliefCalculator
import ie.receiptrelief.core.ReliefTotal
import ie.receiptrelief.core.TaxProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

enum class Screen { HOME, EDIT, SETTINGS }
enum class HomeTab { TAX, RECORDS }

/** The receipt being reviewed or edited. Text fields stay as strings until saved. */
data class Draft(
    val id: Long = 0,
    val provider: String = "",
    val date: String = "",
    val amount: String = "",
    val reimbursed: String = "",
    val relief: Relief = Relief.HEALTH,
    val paidBy: Person = Person.SELF,
    val forWhom: Person = Person.SELF,
    val notes: String = "",
    val imageFiles: List<String> = emptyList(),
    val isHealthRecord: Boolean = false,
    val ocrText: String = "",
    val isNew: Boolean = true,
    val autoFilled: Boolean = false,
    val readFailed: Boolean = false,
)

data class YearSummary(val year: Int, val totals: List<ReliefTotal>, val receipts: List<ReceiptEntity>) {
    val estimatedRefundCents get() = totals.sumOf { it.estimatedRefundCents }
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val c = (app as ReceiptApp).container
    val repo = c.repository

    private val _screen = MutableStateFlow(Screen.HOME)
    val screen = _screen.asStateFlow()
    private val _tab = MutableStateFlow(HomeTab.TAX)
    val tab = _tab.asStateFlow()
    private val _year = MutableStateFlow(LocalDate.now().year)
    val year = _year.asStateFlow()
    private val _draft = MutableStateFlow<Draft?>(null)
    val draft = _draft.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    val profile: StateFlow<TaxProfile> = c.settings.profile
    val receipts = repo.receipts.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val summary: StateFlow<YearSummary> = combine(receipts, _year, profile) { all, y, p ->
        val tax = all.filter { it.taxYear == y && !it.isHealthRecord }
        YearSummary(y, ReliefCalculator.totalsFor(y, tax.map { it.toExpense() }, p), tax)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, YearSummary(LocalDate.now().year, emptyList(), emptyList()))

    val years: List<Int> = Deadlines.openYears(LocalDate.now())

    var appLockEnabled: Boolean
        get() = c.settings.appLockEnabled
        set(v) { c.settings.appLockEnabled = v }

    fun selectYear(y: Int) { _year.value = y }
    fun selectTab(t: HomeTab) { _tab.value = t }
    fun go(s: Screen) { _screen.value = s }
    fun clearMessage() { _message.value = null }
    fun updateDraft(f: (Draft) -> Draft) { _draft.value = _draft.value?.let(f) }
    fun updateProfile(p: TaxProfile) = c.settings.update(p)

    fun onScanned(uris: List<Uri>) = importWith { c.importer.importImages(uris) }
    fun onFilePicked(uri: Uri) = importWith { c.importer.importAny(uri) }

    private fun importWith(block: suspend () -> ImportedPages) {
        viewModelScope.launch {
            _busy.value = true
            try {
                val pages = block()
                if (pages.imageFiles.isEmpty()) {
                    _message.value = "Couldn't open that file."
                    return@launch
                }
                val parsed = parse(pages)
                val healthRecord = _tab.value == HomeTab.RECORDS
                _draft.value = Draft(
                    provider = parsed.provider.orEmpty(),
                    // Left empty when unreadable: today's date would look as if it came from the receipt.
                    date = parsed.date?.format(DATE_FMT).orEmpty(),
                    amount = parsed.amountCents?.let { centsToText(it) }.orEmpty(),
                    relief = if (parsed.relief == Relief.OTHER) Relief.HEALTH else parsed.relief,
                    imageFiles = pages.imageFiles,
                    ocrText = pages.text,
                    isHealthRecord = healthRecord,
                    autoFilled = true,
                    readFailed = pages.readFailed,
                )
                _screen.value = Screen.EDIT
            } catch (e: Exception) {
                _message.value = "Something went wrong reading that receipt: ${e.message}"
            } finally {
                _busy.value = false
            }
        }
    }

    private suspend fun parse(pages: ImportedPages) =
        withContext(Dispatchers.Default) { ReceiptParser.parseAll(listOf(pages.text, pages.boostedText)) }

    /** Reads the open receipt's photo again. Nothing is stored until the user saves. */
    fun readAgain() {
        val open = _draft.value ?: return
        viewModelScope.launch {
            _busy.value = true
            try {
                val pages = c.importer.readAgain(open.imageFiles)
                val parsed = parse(pages)
                // The user may have closed this receipt, or opened another, while it was being read.
                if (_draft.value?.imageFiles != open.imageFiles) return@launch
                updateDraft { d ->
                    d.copy(
                        // What can't be read now keeps its old value.
                        provider = parsed.provider ?: d.provider,
                        date = parsed.date?.format(DATE_FMT) ?: d.date,
                        amount = parsed.amountCents?.let { centsToText(it) } ?: d.amount,
                        ocrText = pages.text.ifBlank { d.ocrText },
                        autoFilled = true,
                        readFailed = pages.readFailed,
                    )
                }
            } finally {
                _busy.value = false
            }
        }
    }

    fun newManual() {
        _draft.value = Draft(date = LocalDate.now().format(DATE_FMT), isHealthRecord = _tab.value == HomeTab.RECORDS)
        _screen.value = Screen.EDIT
    }

    fun edit(r: ReceiptEntity) {
        _draft.value = Draft(
            id = r.id, provider = r.provider, date = r.date.format(DATE_FMT),
            amount = if (r.isHealthRecord && r.amountCents == 0L) "" else centsToText(r.amountCents),
            reimbursed = if (r.reimbursedCents == 0L) "" else centsToText(r.reimbursedCents),
            relief = r.relief, paidBy = r.paidBy, forWhom = r.forWhom, notes = r.notes,
            imageFiles = r.imageFiles, isHealthRecord = r.isHealthRecord, ocrText = r.ocrText, isNew = false,
        )
        _screen.value = Screen.EDIT
    }

    /** Returns an error message, or null when saved. */
    fun saveDraft(): String? {
        val d = _draft.value ?: return null
        val date = parseDate(d.date) ?: return "Enter the date as dd/mm/yyyy"
        if (date.isAfter(LocalDate.now())) return "The date is in the future"
        val amount = if (d.amount.isBlank() && d.isHealthRecord) 0L else textToCents(d.amount) ?: return "Enter the amount paid, e.g. 45.00"
        val reimbursed = if (d.reimbursed.isBlank()) 0L else textToCents(d.reimbursed) ?: return "Check the insurer refund amount"
        if (reimbursed > amount) return "The insurer refund is more than the amount paid"
        if (d.provider.isBlank()) return "Enter who you paid"
        val entity = ReceiptEntity(
            id = d.id, date = date, provider = d.provider.trim(), amountCents = amount, reimbursedCents = reimbursed,
            relief = d.relief, paidBy = d.paidBy, forWhom = d.forWhom, notes = d.notes.trim(),
            imageFiles = d.imageFiles, isHealthRecord = d.isHealthRecord, ocrText = d.ocrText,
        )
        viewModelScope.launch {
            repo.save(entity)
            _year.value = date.year
            _draft.value = null
            _screen.value = Screen.HOME
        }
        return null
    }

    fun discardDraft() {
        val d = _draft.value
        if (d != null && d.isNew) d.imageFiles.forEach { repo.deleteImage(it) }
        _draft.value = null
        _screen.value = Screen.HOME
    }

    fun deleteDraftReceipt() {
        val d = _draft.value ?: return
        viewModelScope.launch {
            repo.byId(d.id)?.let { repo.delete(it) } ?: d.imageFiles.forEach { repo.deleteImage(it) }
            _draft.value = null
            _screen.value = Screen.HOME
            _message.value = "Deleted"
        }
    }

    fun export(year: Int, uri: Uri) {
        viewModelScope.launch {
            _busy.value = true
            try {
                val n = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                        c.exporter.exportYear(year, repo.all(), profile.value, out)
                    } ?: 0
                }
                _message.value = "Exported $n items for $year"
            } catch (e: Exception) {
                _message.value = "Export failed: ${e.message}"
            } finally {
                _busy.value = false
            }
        }
    }

    companion object {
        val DATE_FMT: java.time.format.DateTimeFormatter = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")

        fun parseDate(s: String): LocalDate? = runCatching { LocalDate.parse(s.trim(), DATE_FMT) }.getOrNull()
            ?: ReceiptParser.findDate(s, LocalDate.now().plusDays(1))

        fun centsToText(c: Long) = "%d.%02d".format(c / 100, c % 100)

        fun textToCents(s: String): Long? {
            val clean = s.trim().removePrefix("€").replace(",", "").trim()
            if (clean.isEmpty()) return null
            val v = clean.toBigDecimalOrNull() ?: return null
            if (v.signum() < 0) return null
            return v.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).toLong()
        }
    }
}
