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
import org.rescuemesh.app.RelayedSosSummary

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
    @ColumnInfo(name = "drill_saved_by") val drillSavedBy: String? = null,
    @ColumnInfo(name = "drill_received_from") val drillReceivedFrom: String? = null,
    @ColumnInfo(name = "is_mobile_drill", defaultValue = "0") val isMobileDrill: Boolean = false,
)

@Entity(tableName = "sos_outbox")
internal data class SosOutboxEntity(
    @PrimaryKey val id: String,
    val frame: ByteArray,
    @ColumnInfo(name = "staging_receipt") val stagingReceipt: String? = null,
    @ColumnInfo(name = "peer_receipt") val peerReceipt: String? = null,
)

@Entity(tableName = "relay_inbox")
internal data class RelayInboxEntity(
    @PrimaryKey val id: String,
    val digest: String,
    val frame: ByteArray,
    @ColumnInfo(name = "origin_id") val originId: String,
    @ColumnInfo(name = "expires_at") val expiresAt: Long,
    @ColumnInfo(name = "staging_receipt") val stagingReceipt: String? = null,
    @ColumnInfo(name = "sender_name") val senderName: String? = null,
)

internal data class SosHistoryRow(
    @androidx.room.Embedded val entry: TestSosEntity,
    val queued: Boolean,
    val acceptedByStaging: Boolean,
    val receivedByPeer: Boolean,
)

@Dao
internal interface TestSosDao {
    @Query("""
        SELECT test_sos.*, sos_outbox.id IS NOT NULL AND staging_receipt IS NULL AS queued,
            staging_receipt IS NOT NULL AS acceptedByStaging, peer_receipt IS NOT NULL AS receivedByPeer
        FROM test_sos LEFT JOIN sos_outbox USING (id)
        ORDER BY test_sos.created_at_millis DESC, test_sos.id DESC
    """)
    fun observeHistory(): Flow<List<SosHistoryRow>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(entry: TestSosEntity): Long

    @Query("SELECT * FROM test_sos WHERE id = :id")
    suspend fun findById(id: String): TestSosEntity?

    @Insert
    suspend fun insertOutbox(entry: SosOutboxEntity)

    @Query("""
        SELECT frame FROM sos_outbox WHERE id = :id AND staging_receipt IS NULL
        UNION ALL SELECT frame FROM relay_inbox WHERE id = :id AND staging_receipt IS NULL LIMIT 1
    """)
    suspend fun pendingEnvelope(id: String): ByteArray?

    @Query("""
        SELECT id FROM sos_outbox WHERE staging_receipt IS NULL
        UNION SELECT id FROM relay_inbox WHERE staging_receipt IS NULL
    """)
    fun observePendingEnvelopeIds(): Flow<List<String>>

    @Query("UPDATE sos_outbox SET staging_receipt = :receipt WHERE id = :id AND staging_receipt IS NULL")
    suspend fun saveOriginStagingReceipt(id: String, receipt: String)

    @Query("UPDATE relay_inbox SET staging_receipt = :receipt WHERE id = :id AND staging_receipt IS NULL")
    suspend fun saveRelayStagingReceipt(id: String, receipt: String)

    @Transaction
    suspend fun saveStagingReceipt(id: String, receipt: String) {
        saveOriginStagingReceipt(id, receipt)
        saveRelayStagingReceipt(id, receipt)
    }

    @Query("""
        SELECT frame FROM sos_outbox JOIN test_sos USING (id)
        WHERE staging_receipt IS NULL AND peer_receipt IS NULL AND created_at_millis >= :cutoff
        ORDER BY created_at_millis, sos_outbox.id LIMIT 16
    """)
    suspend fun pendingPeerFrames(cutoff: Long): List<ByteArray>

    @Query("UPDATE sos_outbox SET peer_receipt = :peer WHERE id = :id AND peer_receipt IS NULL")
    suspend fun savePeerReceipt(id: String, peer: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRelay(entry: RelayInboxEntity): Long

    @Query("SELECT digest FROM relay_inbox WHERE id = :id")
    suspend fun relayDigest(id: String): String?

    @Query("DELETE FROM relay_inbox WHERE expires_at <= :now")
    suspend fun expireRelayEntries(now: Long)

    @Query("SELECT COUNT(*) FROM relay_inbox")
    suspend fun relayCount(): Int

    @Transaction
    suspend fun persistRelay(entry: RelayInboxEntity, now: Long): Boolean {
        if (entry.expiresAt <= now || findById(entry.id) != null) return false
        expireRelayEntries(now)
        val existing = relayDigest(entry.id)
        if (existing != null) return existing == entry.digest
        return relayCount() < 256 && insertRelay(entry) != -1L
    }

    @Query("SELECT COUNT(*) FROM relay_inbox")
    fun observeRelayCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM relay_inbox WHERE staging_receipt IS NOT NULL")
    fun observeAcceptedRelayCount(): Flow<Int>

    @Query("""
        SELECT id, sender_name AS senderName, expires_at AS expiresAtMillis,
            staging_receipt IS NOT NULL AS acceptedByStaging
        FROM relay_inbox ORDER BY rowid DESC
    """)
    fun observeRelayHistory(): Flow<List<RelayedSosSummary>>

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
        // A replay can have a new receipt time and a different Nearby display name.
        return existing == entry.copy(
            createdAtMillis = existing.createdAtMillis,
            drillReceivedFrom = existing.drillReceivedFrom,
        )
    }
}

@Database(entities = [TestSosEntity::class, SosOutboxEntity::class, RelayInboxEntity::class], version = 9, exportSchema = true)
internal abstract class RescueDatabase : RoomDatabase() {
    abstract fun testSosDao(): TestSosDao
}

internal object AddMobileDrillMigration : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE test_sos ADD COLUMN is_mobile_drill INTEGER NOT NULL DEFAULT 0")
    }
}

internal object AddRelaySenderMigration : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE relay_inbox ADD COLUMN sender_name TEXT")
    }
}

internal object AddDrillSenderMigration : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE test_sos ADD COLUMN drill_received_from TEXT")
    }
}

internal object AddDrillReceiptMigration : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE test_sos ADD COLUMN drill_saved_by TEXT")
    }
}

internal object AddPeerRelayMigration : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE sos_outbox ADD COLUMN peer_receipt TEXT")
        db.execSQL("""
            CREATE TABLE relay_inbox (
                id TEXT NOT NULL PRIMARY KEY, digest TEXT NOT NULL, frame BLOB NOT NULL,
                origin_id TEXT NOT NULL, expires_at INTEGER NOT NULL, staging_receipt TEXT
            )
        """.trimIndent())
    }
}

internal object AddStagingReceiptMigration : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE sos_outbox ADD COLUMN staging_receipt TEXT")
    }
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
