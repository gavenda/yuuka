package dev.gavenda.yuuka.data.local.dao

import androidx.room3.*
import dev.gavenda.yuuka.data.local.entity.BudgetEntity
import dev.gavenda.yuuka.data.local.entity.IncomePlanEntity
import dev.gavenda.yuuka.data.local.entity.SummaryEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BudgetDao {
    @Query("SELECT * FROM budgets")
    suspend fun all(): List<BudgetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(budget: BudgetEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(budgets: List<BudgetEntity>)

    @Query("SELECT * FROM budgets WHERE categoryId = :categoryId AND ((:month IS NULL AND month IS NULL) OR month = :month) LIMIT 1")
    suspend fun forCategoryAndMonth(categoryId: String, month: String?): BudgetEntity?

    @Query("SELECT * FROM budgets WHERE (:month IS NULL AND month IS NULL) OR month = :month")
    suspend fun forMonth(month: String?): List<BudgetEntity>

    @Query("DELETE FROM budgets WHERE categoryId = :categoryId")
    suspend fun deleteByCategoryId(categoryId: String)

    @Query("DELETE FROM budgets WHERE id = :id")
    suspend fun deleteById(id: String)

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
    suspend fun all(): List<IncomePlanEntity>

    @Query("SELECT * FROM income_plans WHERE (:month IS NULL AND month IS NULL) OR month = :month LIMIT 1")
    suspend fun forMonth(month: String?): IncomePlanEntity?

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

@Dao
interface SummaryDao {
    @Query("SELECT * FROM summaries WHERE month = :month")
    fun observe(month: String): Flow<SummaryEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(summary: SummaryEntity)

    @Query("DELETE FROM summaries")
    suspend fun clear()
}
