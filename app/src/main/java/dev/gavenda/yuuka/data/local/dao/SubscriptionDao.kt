package dev.gavenda.yuuka.data.local.dao

import androidx.room3.*
import dev.gavenda.yuuka.data.local.entity.SubscriptionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SubscriptionDao {
    /** The soonest first, with paused ones after. */
    @Query("SELECT * FROM subscriptions ORDER BY enabled DESC, nextRunOn ASC, payee COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<SubscriptionEntity>>

    @Query("SELECT * FROM subscriptions ORDER BY enabled DESC, nextRunOn ASC, payee COLLATE NOCASE ASC")
    suspend fun all(): List<SubscriptionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(subscriptions: List<SubscriptionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(subscription: SubscriptionEntity)

    @Query("SELECT * FROM subscriptions WHERE id = :id")
    suspend fun byId(id: String): SubscriptionEntity?

    @Query("DELETE FROM subscriptions WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM subscriptions WHERE accountId = :accountId")
    suspend fun deleteByAccountId(accountId: String)

    @Query("UPDATE subscriptions SET categoryId = NULL, categoryName = NULL, categoryColor = NULL WHERE categoryId = :categoryId")
    suspend fun uncategorise(categoryId: String)

    @Query("DELETE FROM subscriptions")
    suspend fun clear()

    @Transaction
    suspend fun replaceAll(subscriptions: List<SubscriptionEntity>) {
        clear()
        insertAll(subscriptions)
    }
}
