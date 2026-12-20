package dev.gavenda.yuuka.data.local.dao

import androidx.room3.*
import dev.gavenda.yuuka.data.local.entity.CashbackRuleEntity
import dev.gavenda.yuuka.data.local.entity.InterestRuleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface InterestRuleDao {
    @Query("SELECT * FROM interest_rules ORDER BY enabled DESC, nextRunOn ASC, id ASC")
    fun observeAll(): Flow<List<InterestRuleEntity>>

    @Query("SELECT * FROM interest_rules ORDER BY enabled DESC, nextRunOn ASC, id ASC")
    suspend fun all(): List<InterestRuleEntity>

    @Query("SELECT * FROM interest_rules WHERE id = :id")
    suspend fun byId(id: String): InterestRuleEntity?

    @Query("SELECT * FROM interest_rules WHERE accountId = :accountId LIMIT 1")
    suspend fun byAccountId(accountId: String): InterestRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rules: List<InterestRuleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: InterestRuleEntity)

    @Query("DELETE FROM interest_rules WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM interest_rules WHERE accountId = :accountId")
    suspend fun deleteByAccountId(accountId: String)

    @Query("UPDATE interest_rules SET categoryId = NULL WHERE categoryId = :categoryId")
    suspend fun uncategorise(categoryId: String)

    @Query("DELETE FROM interest_rules")
    suspend fun clear()

    @Transaction
    suspend fun replaceAll(rules: List<InterestRuleEntity>) {
        clear()
        insertAll(rules)
    }
}

@Dao
interface CashbackRuleDao {
    @Query("SELECT * FROM cashback_rules ORDER BY enabled DESC, rateBp DESC, id ASC")
    fun observeAll(): Flow<List<CashbackRuleEntity>>

    @Query("SELECT * FROM cashback_rules ORDER BY enabled DESC, rateBp DESC, id ASC")
    suspend fun all(): List<CashbackRuleEntity>

    @Query("SELECT * FROM cashback_rules WHERE id = :id")
    suspend fun byId(id: String): CashbackRuleEntity?

    @Query("SELECT * FROM cashback_rules WHERE accountId = :accountId LIMIT 1")
    suspend fun byAccountId(accountId: String): CashbackRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rules: List<CashbackRuleEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: CashbackRuleEntity)

    @Query("DELETE FROM cashback_rules WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM cashback_rules WHERE accountId = :accountId")
    suspend fun deleteByAccountId(accountId: String)

    @Query("UPDATE cashback_rules SET categoryId = NULL WHERE categoryId = :categoryId")
    suspend fun uncategorise(categoryId: String)

    @Query("DELETE FROM cashback_rules")
    suspend fun clear()

    @Transaction
    suspend fun replaceAll(rules: List<CashbackRuleEntity>) {
        clear()
        insertAll(rules)
    }
}
