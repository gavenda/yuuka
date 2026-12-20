package dev.gavenda.yuuka.data.local.dao

import androidx.room3.*
import dev.gavenda.yuuka.data.local.entity.BudgetEntity
import dev.gavenda.yuuka.data.local.entity.IncomePlanEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budgets")
    fun observeAll(): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budgets")
    suspend fun all(): List<BudgetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(budget: BudgetEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(budgets: List<BudgetEntity>)

    @Query("SELECT * FROM budgets WHERE categoryId = :categoryId LIMIT 1")
    suspend fun forCategory(categoryId: String): BudgetEntity?

    @Query("DELETE FROM budgets WHERE categoryId = :categoryId")
    suspend fun deleteByCategoryId(categoryId: String)

    @Query("DELETE FROM budgets")
    suspend fun clear()

    @Transaction
    suspend fun replaceAll(budgets: List<BudgetEntity>) {
        clear()
        insertAll(budgets)
    }
}

@Dao
interface IncomePlanDao {
    @Query("SELECT * FROM income_plans")
    fun observeAll(): Flow<List<IncomePlanEntity>>

    @Query("SELECT * FROM income_plans")
    suspend fun all(): List<IncomePlanEntity>

    @Query("SELECT * FROM income_plans LIMIT 1")
    suspend fun current(): IncomePlanEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(plan: IncomePlanEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(plans: List<IncomePlanEntity>)

    @Query("DELETE FROM income_plans")
    suspend fun clear()

    @Transaction
    suspend fun replaceAll(plans: List<IncomePlanEntity>) {
        clear()
        insertAll(plans)
    }
}
