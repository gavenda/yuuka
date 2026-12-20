package dev.gavenda.yuuka.di

import dev.gavenda.yuuka.repository.*
import dev.gavenda.yuuka.sync.*
import dev.gavenda.yuuka.update.AppUpdater
import org.koin.androidx.workmanager.dsl.workerOf
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

val repositoryModule = module {
    singleOf(::SyncRepository)
    singleOf(::SubscriptionRunner)
    singleOf(::InterestRunner)
    singleOf(::MarketDataRunner)
    singleOf(::LedgerRepository)
    singleOf(::PayeeRepository)
    singleOf(::TransactionRepository)
    singleOf(::BudgetRepository)
    singleOf(::SubscriptionRepository)
    singleOf(::RewardRepository)
    singleOf(::InvestmentRepository)
    singleOf(::AppUpdater)

    workerOf(::BackgroundSyncWorker)
}
