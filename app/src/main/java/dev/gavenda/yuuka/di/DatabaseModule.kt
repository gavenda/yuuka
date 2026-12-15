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

    single { get<YuukaDatabase>().accountDao() }
    single { get<YuukaDatabase>().accountTypeDao() }
    single { get<YuukaDatabase>().categoryDao() }
    single { get<YuukaDatabase>().tagDao() }
    single { get<YuukaDatabase>().settingsDao() }
    single { get<YuukaDatabase>().transferDao() }
    single { get<YuukaDatabase>().transactionDao() }
    single { get<YuukaDatabase>().budgetDao() }
    single { get<YuukaDatabase>().incomePlanDao() }
    single { get<YuukaDatabase>().summaryDao() }
    single { get<YuukaDatabase>().payeeDao() }
    single { get<YuukaDatabase>().roundUpRuleDao() }
    single { get<YuukaDatabase>().subscriptionDao() }
    single { get<YuukaDatabase>().investmentDao() }
}
