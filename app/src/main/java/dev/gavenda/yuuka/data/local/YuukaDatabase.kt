package dev.gavenda.yuuka.data.local

import androidx.room3.Database
import androidx.room3.RoomDatabase
import dev.gavenda.yuuka.data.local.dao.*
import dev.gavenda.yuuka.data.local.entity.*

/**
 * Room is the app's fast local reactive store: every screen observes Flows from
 * here, while Cloud Firestore is the cloud source of truth synced via
 * [dev.gavenda.yuuka.data.remote.FirestoreStore].
 */
@Database(
    entities = [
        AccountTypeEntity::class,
        AccountEntity::class,
        CategoryEntity::class,
        TagEntity::class,
        SettingsEntity::class,
        TransactionEntity::class,
        TransactionTagEntity::class,
        BudgetEntity::class,
        IncomePlanEntity::class,
        PayeeEntity::class,
        RoundUpRuleEntity::class,
        SubscriptionEntity::class,
        InterestRuleEntity::class,
        CashbackRuleEntity::class,
        SecurityEntity::class,
        TradeEntity::class,
        StockPriceEntity::class,
        StockPriceGapEntity::class,
        FundProviderEntity::class,
    ],
    // 22: Add interest_rules and cashback_rules tables for Interest & Cashback automations.
    version = 22,
    exportSchema = false,
)
abstract class YuukaDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun accountTypeDao(): AccountTypeDao
    abstract fun categoryDao(): CategoryDao
    abstract fun tagDao(): TagDao
    abstract fun settingsDao(): SettingsDao
    abstract fun transactionDao(): TransactionDao
    abstract fun budgetDao(): BudgetDao
    abstract fun incomePlanDao(): IncomePlanDao
    abstract fun payeeDao(): PayeeDao
    abstract fun roundUpRuleDao(): RoundUpRuleDao
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun interestRuleDao(): InterestRuleDao
    abstract fun cashbackRuleDao(): CashbackRuleDao
    abstract fun investmentDao(): InvestmentDao
}
