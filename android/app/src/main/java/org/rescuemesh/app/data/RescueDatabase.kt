package org.rescuemesh.app.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "test_sos")
internal data class TestSosEntity(
    @PrimaryKey val id: String,
    val category: String,
    val note: String,
    @ColumnInfo(name = "created_at_millis") val createdAtMillis: Long,
    val latitude: Double?,
    val longitude: Double?,
    @ColumnInfo(name = "accuracy_meters") val accuracyMeters: Float?,
    @ColumnInfo(name = "fix_captured_at_millis") val fixCapturedAtMillis: Long?,
)

@Entity(tableName = "sos_outbox")
internal data class SosOutboxEntity(@PrimaryKey val id: String, val frame: ByteArray)

internal data class SosHistoryRow(
    @androidx.room.Embedded val entry: TestSosEntity,
    val queued: Boolean,
)

@Dao
internal interface TestSosDao {
    @Query("""
        SELECT test_sos.*, EXISTS(SELECT 1 FROM sos_outbox WHERE sos_outbox.id = test_sos.id) AS queued
        FROM test_sos ORDER BY created_at_millis DESC, id DESC
    """)
    fun observeHistory(): Flow<List<SosHistoryRow>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(entry: TestSosEntity): Long

    @Query("SELECT * FROM test_sos WHERE id = :id")
    suspend fun findById(id: String): TestSosEntity?

    @Insert
    suspend fun insertOutbox(entry: SosOutboxEntity)

    @Transaction
    suspend fun saveOrigin(entry: TestSosEntity, frame: ByteArray?) {
        if (insertIfAbsent(entry) != -1L && frame != null) {
            insertOutbox(SosOutboxEntity(entry.id, frame))
        }
    }

    @Transaction
    suspend fun persistDemo(entry: TestSosEntity): Boolean {
        if (insertIfAbsent(entry) != -1L) return true
        val existing = findById(entry.id) ?: return false
        // A replay has a different local receipt timestamp and the same fixed content.
        return existing == entry.copy(createdAtMillis = existing.createdAtMillis)
    }
}

@Database(entities = [TestSosEntity::class, SosOutboxEntity::class], version = 3, exportSchema = true)
internal abstract class RescueDatabase : RoomDatabase() {
    abstract fun testSosDao(): TestSosDao
}

internal object AddSosOutboxMigration : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS sos_outbox (id TEXT NOT NULL PRIMARY KEY, frame BLOB NOT NULL)")
    }
}

internal object AddSosLocationMigration : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE test_sos ADD COLUMN latitude REAL")
        db.execSQL("ALTER TABLE test_sos ADD COLUMN longitude REAL")
        db.execSQL("ALTER TABLE test_sos ADD COLUMN accuracy_meters REAL")
        db.execSQL("ALTER TABLE test_sos ADD COLUMN fix_captured_at_millis INTEGER")
    }
}
