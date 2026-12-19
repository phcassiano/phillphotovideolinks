package br.cardex.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import br.cardex.app.data.export.LocalDataManager
import br.cardex.app.data.local.db.AppDatabase
import br.cardex.app.data.local.prefs.SettingsRepository
import br.cardex.app.data.privacy.ImagePrivacyProcessor
import br.cardex.app.data.recognition.RecognitionService
import br.cardex.app.data.recognition.mock.MockVehicleRecognitionProvider
import br.cardex.app.data.recognition.remote.RemoteVehicleRecognitionProvider
import br.cardex.app.data.repository.GarageRepository
import br.cardex.app.data.repository.ScanPipeline
import br.cardex.app.data.repository.ScanSessionStore
import java.io.File

/** Injeção de dependência manual: simples e suficiente para o MVP. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val garageDir = File(appContext.filesDir, "garage")
    private val scanCacheDir = File(appContext.cacheDir, "scans")

    val database: AppDatabase by lazy { AppDatabase.create(appContext) }
    val settings = SettingsRepository(appContext)
    val garage: GarageRepository by lazy { GarageRepository(database, garageDir) }
    val scanSessions = ScanSessionStore()

    private val mockProvider = MockVehicleRecognitionProvider(scenario = { settings.current().mockScenario })

    private val remoteProvider: RemoteVehicleRecognitionProvider? =
        BuildConfig.RECOGNITION_BASE_URL.takeIf { it.startsWith("https://") || (BuildConfig.DEBUG && it.startsWith("http://")) }
            ?.let { RemoteVehicleRecognitionProvider(
                baseUrl = it,
                isOnline = ::isOnline,
                client = RemoteVehicleRecognitionProvider.defaultClient(BuildConfig.RECOGNITION_CLIENT_TOKEN),
            ) }

    val recognition = RecognitionService(settings, mockProvider, remoteProvider)

    val scanPipeline: ScanPipeline by lazy { ScanPipeline(ImagePrivacyProcessor(), recognition, scanCacheDir) }

    val localData: LocalDataManager by lazy {
        LocalDataManager(appContext, database, settings, scanSessions, garageDir, scanCacheDir)
    }

    fun isOnline(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
