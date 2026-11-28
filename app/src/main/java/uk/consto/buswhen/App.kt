package uk.consto.buswhen

import android.app.Application
import androidx.work.Configuration
import androidx.work.WorkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import uk.consto.buswhen.worker.NaptanSyncWorker
import uk.consto.buswhen.worker.WidgetRefreshWorker
import java.io.File
import org.osmdroid.config.Configuration as OsmdroidConfiguration

class App : Application(), Configuration.Provider {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val workManagerConfiguration: Configuration
        get() =
            Configuration.Builder()
                .setMinimumLoggingLevel(android.util.Log.INFO)
                .build()

    override fun onCreate() {
        super.onCreate()
        configureOsmdroid()
        WorkManager.getInstance(this)
        // Kick off first-run import and periodic upkeep; both are idempotent.
        appScope.launch { NaptanSyncWorker.ensureScheduled(this@App) }
        WidgetRefreshWorker.ensureScheduled(this)
    }

    private fun configureOsmdroid() {
        // Point osmdroid's cache at app-private storage so no WRITE_EXTERNAL_STORAGE is needed.
        val cacheRoot = File(cacheDir, "osmdroid")
        cacheRoot.mkdirs()
        OsmdroidConfiguration.getInstance().apply {
            osmdroidBasePath = cacheRoot
            osmdroidTileCache = File(cacheRoot, "tiles").apply { mkdirs() }
            userAgentValue = BuildConfig.APPLICATION_ID
        }
    }
}
