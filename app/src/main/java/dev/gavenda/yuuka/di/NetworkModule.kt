package dev.gavenda.yuuka.di

import dev.gavenda.yuuka.BuildConfig
import dev.gavenda.yuuka.auth.AuthManager
import dev.gavenda.yuuka.data.remote.*
import dev.gavenda.yuuka.domain.AppPreferences
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module
import java.util.concurrent.TimeUnit

val networkModule = module {
    singleOf(::AuthManager)
    singleOf(::AppPreferences)
    single { Json { ignoreUnknownKeys = true } }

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

    singleOf(::FirestoreStore)
    singleOf(::FxClient)
    singleOf(::PhisixClient)
    singleOf(::UitfClient)
    singleOf(::YahooEtfClient)
}
