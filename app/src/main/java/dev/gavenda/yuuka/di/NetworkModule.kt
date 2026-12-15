package dev.gavenda.yuuka.di

import dev.gavenda.yuuka.BuildConfig
import dev.gavenda.yuuka.auth.AuthManager
import dev.gavenda.yuuka.data.remote.*
import dev.gavenda.yuuka.domain.AmountVisibility
import dev.gavenda.yuuka.domain.RailPreference
import dev.gavenda.yuuka.domain.ThemePreference
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module
import java.util.concurrent.TimeUnit

val networkModule = module {
    single { AuthManager(androidContext()) }
    single { AmountVisibility(androidContext()) }
    single { RailPreference(androidContext()) }
    single { ThemePreference(androidContext()) }

    single {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor(
                HttpLoggingInterceptor().apply {
                    level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE
                },
            )
            .build()
    }

    single { FirestoreStore(get()) }
    single { FxClient(get()) }
    single { PhisixClient(get()) }
    single { UitfClient(get()) }
    single { YahooEtfClient(get()) }
}
