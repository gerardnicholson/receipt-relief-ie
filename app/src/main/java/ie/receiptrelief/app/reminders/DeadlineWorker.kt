package ie.receiptrelief.app.reminders

import ie.receiptrelief.app.data.taxYear
import ie.receiptrelief.app.data.toExpense
import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ie.receiptrelief.app.MainActivity
import ie.receiptrelief.app.R
import ie.receiptrelief.app.ReceiptApp
import ie.receiptrelief.core.Deadlines
import ie.receiptrelief.core.formatEuro
import java.time.LocalDate
import java.time.Month
import java.util.concurrent.TimeUnit

/**
 * Runs once a day, on the phone only. In December it warns that the oldest open tax year is about
 * to close (Revenue's four-year rule); in January it nudges the person to claim last year.
 * At most one notification a week.
 */
class DeadlineWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as ReceiptApp
        val today = LocalDate.now()
        val settings = app.container.settings
        if (today.toEpochDay() - settings.lastReminderEpochDay < 7) return Result.success()

        val receipts = app.container.repository.all().filter { !it.isHealthRecord }
        val message: Pair<String, String>? = when (today.month) {
            Month.DECEMBER -> {
                val year = Deadlines.oldestOpenYear(today)
                val net = receipts.filter { it.taxYear == year }.sumOf { it.toExpense().netCents }
                val days = Deadlines.daysLeftForOldest(today)
                "Claims for $year close in $days days" to
                    (if (net > 0) "You recorded ${formatEuro(net)} of expenses in $year. Claim in Revenue myAccount before 31 December."
                    else "Any $year receipts must be claimed in Revenue myAccount before 31 December.")
            }
            Month.JANUARY, Month.FEBRUARY -> {
                val year = today.year - 1
                val net = receipts.filter { it.taxYear == year }.sumOf { it.toExpense().netCents }
                if (net > 0) "Claim your $year reliefs" to "You recorded ${formatEuro(net)} of expenses in $year. File your Income Tax Return in myAccount." else null
            }
            else -> null
        }
        if (message != null && notify(message.first, message.second)) {
            settings.lastReminderEpochDay = today.toEpochDay()
        }
        return Result.success()
    }

    @SuppressLint("MissingPermission")
    private fun notify(title: String, text: String): Boolean {
        val ctx = applicationContext
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val intent = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(intent)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(1, n)
        return true
    }

    companion object {
        const val CHANNEL = "deadlines"

        fun schedule(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Claim deadlines", NotificationManager.IMPORTANCE_DEFAULT))
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "deadline-check",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<DeadlineWorker>(1, TimeUnit.DAYS).build(),
            )
        }
    }
}
