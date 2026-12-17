package org.rescuemesh.app

import android.app.Application
import androidx.room.Room
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.rescuemesh.app.data.RescueDatabase
import org.rescuemesh.app.data.GpsLocationSource
import org.rescuemesh.app.data.AddSosLocationMigration
import org.rescuemesh.app.data.AddSosOutboxMigration
import org.rescuemesh.app.data.AddStagingReceiptMigration
import org.rescuemesh.app.data.AddPeerRelayMigration
import org.rescuemesh.app.data.AddDrillReceiptMigration
import org.rescuemesh.app.data.AddDrillSenderMigration
import org.rescuemesh.app.data.AddRelaySenderMigration
import org.rescuemesh.app.data.AddMobileDrillMigration
import org.rescuemesh.app.data.RoomSosRepository

class RescueMeshApplication : Application() {
    private val uploadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val enrollment by lazy { DeviceEnrollment(this) }

    val sosLocationSource: SosLocationSource by lazy { GpsLocationSource(this) }

    internal val sosRepository: RoomSosRepository by lazy {
        val database = Room.databaseBuilder(this, RescueDatabase::class.java, "rescuemesh.db")
            .addMigrations(
                AddSosLocationMigration, AddSosOutboxMigration, AddStagingReceiptMigration,
                AddPeerRelayMigration, AddDrillReceiptMigration, AddDrillSenderMigration, AddRelaySenderMigration,
                AddMobileDrillMigration,
            )
            .build()
        RoomSosRepository(database.testSosDao(), enrollment::sealForOutbox)
    }

    internal val stagingUploader: StagingUploader by lazy {
        StagingUploader(sosRepository::pendingEnvelope, enrollment::uploadQueuedSos, sosRepository::saveStagingReceipt)
    }

    override fun onCreate() {
        super.onCreate()
        uploadScope.launch {
            val workManager = WorkManager.getInstance(this@RescueMeshApplication)
            val scheduled = mutableSetOf<String>()
            // Observe committed rows, including work that survived termination before scheduling.
            sosRepository.observePendingEnvelopeIds().collect { pending ->
                scheduled.retainAll(pending.toSet())
                pending.filter(scheduled::add).forEach { StagingUploadWorker.enqueue(workManager, it) }
            }
        }
    }
}
