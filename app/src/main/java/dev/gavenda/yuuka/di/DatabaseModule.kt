package dev.gavenda.yuuka.di

import androidx.room3.Room
import dev.gavenda.yuuka.data.local.YuukaDatabase
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val databaseModule = module {
    single {
        // Room is the fast local reactive store; Cloud Firestore is the cloud
        // source of truth, so schema changes safely drop and re-hydrate.
        Room.databaseBuilder(androidContext(), YuukaDatabase::class.java, "yuuka.db")
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }
}
