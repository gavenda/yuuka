package dev.gavenda.yuuka

import android.app.Application
import android.content.Context
import android.util.Log
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import dev.gavenda.yuuka.auth.AuthManager
import dev.gavenda.yuuka.auth.AuthState
import dev.gavenda.yuuka.di.databaseModule
import dev.gavenda.yuuka.di.networkModule
import dev.gavenda.yuuka.di.repositoryModule
import dev.gavenda.yuuka.di.viewModelModule
import dev.gavenda.yuuka.repository.SyncRepository
import dev.gavenda.yuuka.sync.BackgroundSyncWorker
import dev.gavenda.yuuka.sync.InterestRunner
import dev.gavenda.yuuka.sync.MarketDataRunner
import dev.gavenda.yuuka.sync.SubscriptionRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.koin.android.ext.android.get
import org.koin.android.ext.android.inject
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.context.startKoin
import org.koin.core.logger.Level

private const val TAG = "YuukaApplication"

class YuukaApplication : Application(), SingletonImageLoader.Factory {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()

        startKoin {
            androidLogger(if (BuildConfig.DEBUG) Level.ERROR else Level.NONE)
            androidContext(this@YuukaApplication)
            workManagerFactory()
            modules(networkModule, databaseModule, repositoryModule, viewModelModule)
        }

        startSyncing()
    }

    private fun startSyncing() {
        val auth: AuthManager by inject()
        val sync: SyncRepository by inject()
        val subscriptions: SubscriptionRunner by inject()
        val interest: InterestRunner by inject()
        val market: MarketDataRunner by inject()

        BackgroundSyncWorker.schedule(this)

        auth.signedOut
            .onEach { sync.clearLocalData() }
            .launchIn(scope)

        auth.authState
            .map { (it as? AuthState.Authenticated)?.uid }
            .distinctUntilChanged()
            .onEach { uid ->
                if (uid != null) {
                    scope.launch {
                        runCatching { sync.fullSync() }
                            .onFailure { Log.w(TAG, "Initial Firestore sync failed", it) }
                        runCatching { subscriptions.runDue() }
                            .onFailure { Log.w(TAG, "Subscription catch-up failed", it) }
                        runCatching { interest.runDue() }
                            .onFailure { Log.w(TAG, "Interest catch-up failed", it) }
                        runCatching { market.runAll() }
                            .onFailure { Log.w(TAG, "Market data refresh failed", it) }
                    }
                }
            }
            .launchIn(scope)
    }

    /**
     * Account logos hosted on Wikimedia require a descriptive User-Agent.
     */
    override fun newImageLoader(context: Context): ImageLoader {
        val client = get<OkHttpClient>().newBuilder()
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", "Yuuka/${BuildConfig.VERSION_NAME} (dev.gavenda.yuuka)")
                        .build(),
                )
            }
            .build()

        return ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = client)) }
            .build()
    }
}
