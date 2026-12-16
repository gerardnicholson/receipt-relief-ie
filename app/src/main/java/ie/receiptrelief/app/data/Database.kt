package ie.receiptrelief.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import ie.receiptrelief.core.Expense
import ie.receiptrelief.core.Person
import ie.receiptrelief.core.Relief
import kotlinx.coroutines.flow.Flow
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.time.LocalDate

@Entity(tableName = "receipts")
data class ReceiptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: LocalDate,
    val provider: String,
    val amountCents: Long,
    val reimbursedCents: Long = 0,
    val relief: Relief,
    val paidBy: Person = Person.SELF,
    val forWhom: Person = Person.SELF,
    val notes: String = "",
    /** Encrypted image files, relative to the app's private receipts folder. */
    val imageFiles: List<String> = emptyList(),
    /** Health record kept in the vault, not counted towards any tax relief. */
    val isHealthRecord: Boolean = false,
    val ocrText: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

val ReceiptEntity.taxYear: Int get() = date.year
fun ReceiptEntity.toExpense() = Expense(taxYear, relief, amountCents, reimbursedCents, paidBy)

class Converters {
    @TypeConverter fun dateToLong(d: LocalDate): Long = d.toEpochDay()
    @TypeConverter fun longToDate(v: Long): LocalDate = LocalDate.ofEpochDay(v)
    @TypeConverter fun reliefToString(r: Relief): String = r.name
    @TypeConverter fun stringToRelief(s: String): Relief = runCatching { Relief.valueOf(s) }.getOrDefault(Relief.OTHER)
    @TypeConverter fun personToString(p: Person): String = p.name
    @TypeConverter fun stringToPerson(s: String): Person = runCatching { Person.valueOf(s) }.getOrDefault(Person.SELF)
    @TypeConverter fun listToString(l: List<String>): String = l.joinToString("\n")
    @TypeConverter fun stringToList(s: String): List<String> = if (s.isEmpty()) emptyList() else s.split("\n")
}

@Dao
interface ReceiptDao {
    @Query("SELECT * FROM receipts ORDER BY date DESC, id DESC")
    fun observeAll(): Flow<List<ReceiptEntity>>

    @Query("SELECT * FROM receipts ORDER BY date DESC, id DESC")
    suspend fun all(): List<ReceiptEntity>

    @Query("SELECT * FROM receipts WHERE id = :id")
    suspend fun byId(id: Long): ReceiptEntity?

    @Upsert
    suspend fun upsert(receipt: ReceiptEntity): Long

    @Delete
    suspend fun delete(receipt: ReceiptEntity)
}

@Database(entities = [ReceiptEntity::class], version = 1, exportSchema = true)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun receipts(): ReceiptDao

    companion object {
        fun open(context: Context, passphrase: ByteArray): AppDatabase {
            System.loadLibrary("sqlcipher")
            return Room.databaseBuilder(context, AppDatabase::class.java, "receipts.db")
                .openHelperFactory(SupportOpenHelperFactory(passphrase))
                .build()
        }
    }
}
