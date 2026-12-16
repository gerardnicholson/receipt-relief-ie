package ie.receiptrelief.app

import android.app.Application
import android.content.Context
import ie.receiptrelief.app.data.AppDatabase
import ie.receiptrelief.app.data.ReceiptRepository
import ie.receiptrelief.app.data.Settings
import ie.receiptrelief.app.export.Exporter
import ie.receiptrelief.app.reminders.DeadlineWorker
import ie.receiptrelief.app.scan.Importer
import ie.receiptrelief.app.security.Crypto

class AppContainer(context: Context) {
    val crypto = Crypto(context)
    val database: AppDatabase by lazy { AppDatabase.open(context, crypto.databasePassphrase()) }
    val repository by lazy { ReceiptRepository(context, database.receipts(), crypto) }
    val importer by lazy { Importer(context, repository) }
    val exporter by lazy { Exporter(repository) }
    val settings = Settings(context)
}

class ReceiptApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        DeadlineWorker.schedule(this)
    }
}
