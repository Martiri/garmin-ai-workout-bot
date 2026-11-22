package it.franco.garmincoach

import android.app.Application
import it.franco.garmincoach.sync.DriveSyncScheduler
import it.franco.garmincoach.sync.SyncStateStore

/**
 * Application class di Garmin AI Coach: garantisce che il sync mattutino alle 06:00
 * resti schedulato dopo avvii, aggiornamenti o cambi fuso orario.
 */
class GarminCoachApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val store = SyncStateStore(this)
        if (store.isDailySyncEnabled()) {
            DriveSyncScheduler.ensureDailyMorningSyncScheduled(this, store)
        }
    }
}
