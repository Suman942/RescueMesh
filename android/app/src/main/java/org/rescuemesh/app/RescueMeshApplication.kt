package org.rescuemesh.app

import android.app.Application
import androidx.room.Room
import org.rescuemesh.app.data.RescueDatabase
import org.rescuemesh.app.data.GpsLocationSource
import org.rescuemesh.app.data.AddSosLocationMigration
import org.rescuemesh.app.data.AddSosOutboxMigration
import org.rescuemesh.app.data.RoomSosRepository

class RescueMeshApplication : Application() {
    val sosLocationSource: SosLocationSource by lazy { GpsLocationSource(this) }

    internal val sosRepository: RoomSosRepository by lazy {
        val database = Room.databaseBuilder(this, RescueDatabase::class.java, "rescuemesh.db")
            .addMigrations(AddSosLocationMigration, AddSosOutboxMigration)
            .build()
        RoomSosRepository(database.testSosDao(), DeviceEnrollment(this)::sealForOutbox)
    }
}
