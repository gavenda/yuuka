package dev.gavenda.yuuka.di

import dev.gavenda.yuuka.repository.*
import dev.gavenda.yuuka.sync.*
import dev.gavenda.yuuka.update.AppUpdater
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.workmanager.dsl.workerOf
import org.koin.dsl.module

val repositoryModule = module {
    single { NetworkMonitor(androidContext()) }

    single {
        SyncRepository(
            database = get(),
            firestore = get(),
            accountDao = get(),
            accountTypeDao = get(),
            categoryDao = get(),
            tagDao = get(),
            settingsDao = get(),
            roundUpRuleDao = get(),
            transferDao = get(),
            transactionDao = get(),
            budgetDao = get(),
            incomePlanDao = get(),
            summaryDao = get(),
            payeeDao = get(),
            subscriptionDao = get(),
            investmentDao = get(),
        )
    }

    single {
        SubscriptionRunner(
            firestore = get(),
            subscriptionDao = get(),
            transactionDao = get(),
            accountDao = get(),
            categoryDao = get(),
            syncRepository = get(),
        )
    }

    single {
        MarketDataRunner(
            firestore = get(),
            investmentDao = get(),
            phisix = get(),
            uitf = get(),
            yahoo = get(),
            syncRepository = get(),
        )
    }

    single {
        LedgerRepository(
            firestore = get(),
            syncRepository = get(),
            accountDao = get(),
            accountTypeDao = get(),
            categoryDao = get(),
            settingsDao = get(),
            roundUpRuleDao = get(),
            tagDao = get(),
            transactionDao = get(),
            transferDao = get(),
            budgetDao = get(),
            payeeDao = get(),
            subscriptionDao = get(),
            investmentDao = get(),
        )
    }

    single { PayeeRepository(get(), get(), get(), get()) }

    single {
        TransactionRepository(
            firestore = get(),
            fxClient = get(),
            syncRepository = get(),
            payeeRepository = get(),
            dao = get(),
            transferDao = get(),
            accountDao = get(),
            categoryDao = get(),
            roundUpRuleDao = get(),
            investmentDao = get(),
        )
    }

    single {
        BudgetRepository(
            firestore = get(),
            syncRepository = get(),
            settingsDao = get(),
            accountDao = get(),
            categoryDao = get(),
            transactionDao = get(),
            budgetDao = get(),
            incomePlanDao = get(),
            summaryDao = get(),
            investmentDao = get(),
        )
    }

    single { SubscriptionRepository(get(), get(), get(), get(), get()) }

    single {
        InvestmentRepository(
            firestore = get(),
            syncRepository = get(),
            yahooEtfClient = get(),
            marketDataRunner = get(),
            dao = get(),
            transactionDao = get(),
            accountDao = get(),
            categoryDao = get(),
        )
    }

    // Offers and installs a newer release from GitHub on a fresh open.
    single { AppUpdater(androidContext()) }

    workerOf(::BackgroundSyncWorker)
}
