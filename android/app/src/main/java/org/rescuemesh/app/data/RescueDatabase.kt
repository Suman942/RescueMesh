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

@Dao
internal interface TestSosDao {
    @Query("SELECT * FROM test_sos ORDER BY created_at_millis DESC, id DESC")
    fun observeHistory(): Flow<List<TestSosEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(entry: TestSosEntity): Long

    @Query("SELECT * FROM test_sos WHERE id = :id")
    suspend fun findById(id: String): TestSosEntity?

    @Transaction
    suspend fun persistDemo(entry: TestSosEntity): Boolean {
        if (insertIfAbsent(entry) != -1L) return true
        val existing = findById(entry.id) ?: return false
        // A replay has a different local receipt timestamp and the same fixed content.
        return existing == entry.copy(createdAtMillis = existing.createdAtMillis)
    }
}

@Database(entities = [TestSosEntity::class], version = 2, exportSchema = true)
internal abstract class RescueDatabase : RoomDatabase() {
    abstract fun testSosDao(): TestSosDao
}

internal object AddSosLocationMigration : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE test_sos ADD COLUMN latitude REAL")
        db.execSQL("ALTER TABLE test_sos ADD COLUMN longitude REAL")
        db.execSQL("ALTER TABLE test_sos ADD COLUMN accuracy_meters REAL")
        db.execSQL("ALTER TABLE test_sos ADD COLUMN fix_captured_at_millis INTEGER")
    }
}
