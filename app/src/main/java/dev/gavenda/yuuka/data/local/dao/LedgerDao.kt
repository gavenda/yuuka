package dev.gavenda.yuuka.data.local.dao

import androidx.room3.*
import dev.gavenda.yuuka.data.local.entity.*
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY archived ASC, name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<AccountEntity>>

    @Query("SELECT * FROM accounts ORDER BY archived ASC, name COLLATE NOCASE ASC")
    suspend fun all(): List<AccountEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(accounts: List<AccountEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(account: AccountEntity)

    @Query("SELECT * FROM accounts WHERE id = :id")
    suspend fun byId(id: String): AccountEntity?

    @Query("DELETE FROM accounts WHERE id = :id")
    suspend fun deleteById(id: String)

    /** Archived accounts included: a type they hold is still in use. */
    @Query("SELECT COUNT(*) FROM accounts WHERE typeId = :typeId")
    suspend fun countByType(typeId: String): Int

    @Query("DELETE FROM accounts")
    suspend fun clear()

    @Transaction
    suspend fun replaceAll(accounts: List<AccountEntity>) {
        clear()
        insertAll(accounts)
    }
}

@Dao
interface AccountTypeDao {
    @Query("SELECT * FROM account_types ORDER BY sortOrder ASC, name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<AccountTypeEntity>>

    @Query("SELECT * FROM account_types ORDER BY sortOrder ASC, name COLLATE NOCASE ASC")
    suspend fun all(): List<AccountTypeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(types: List<AccountTypeEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(type: AccountTypeEntity)

    @Query("SELECT * FROM account_types WHERE id = :id")
    suspend fun byId(id: String): AccountTypeEntity?

    @Query("UPDATE account_types SET sortOrder = :sortOrder, updatedAt = :updatedAt WHERE id = :id AND sortOrder != :sortOrder")
    suspend fun setSortOrder(id: String, sortOrder: Int, updatedAt: String)

    /** Each type takes its place in [ids] as its sort order, all at once. */
    @Transaction
    suspend fun reorder(ids: List<String>, updatedAt: String) {
        ids.forEachIndexed { index, id -> setSortOrder(id, index, updatedAt) }
    }

    @Query("DELETE FROM account_types WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM account_types")
    suspend fun clear()

    @Transaction
    suspend fun replaceAll(types: List<AccountTypeEntity>) {
        clear()
        insertAll(types)
    }
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY kind ASC, sortOrder ASC, name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY kind ASC, sortOrder ASC, name COLLATE NOCASE ASC")
    suspend fun all(): List<CategoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(categories: List<CategoryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(category: CategoryEntity)

    /** The system category with this key (`SystemCategories`), which a trade's cash is filed under. */
    @Query("SELECT * FROM categories WHERE system = :system LIMIT 1")
    suspend fun bySystem(system: String): CategoryEntity?

    @Query("SELECT * FROM categories WHERE id = :id")
    suspend fun byId(id: String): CategoryEntity?

    @Query("SELECT * FROM categories WHERE parentId = :parentId")
    suspend fun childrenOf(parentId: String): List<CategoryEntity>

    /** Deleting a category never destroys history: the transactions that wore it fall back to uncategorised. */
    @Query("UPDATE transactions SET categoryId = NULL, categoryName = NULL, categoryColor = NULL WHERE categoryId = :id")
    suspend fun uncategorise(id: String)

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun deleteById(id: String)

    @Transaction
    suspend fun deleteAndUncategorise(id: String) {
        uncategorise(id)
        deleteById(id)
    }

    @Query("DELETE FROM categories")
    suspend fun clear()

    @Transaction
    suspend fun replaceAll(categories: List<CategoryEntity>) {
        clear()
        insertAll(categories)
    }
}

@Dao
interface TagDao {
    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE")
    suspend fun all(): List<TagEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(tags: List<TagEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(tag: TagEntity)

    @Query("SELECT * FROM tags WHERE id = :id")
    suspend fun byId(id: String): TagEntity?

    /** Only the label comes off — the transactions stay, so just the links go. */
    @Query("DELETE FROM transaction_tags WHERE tagId = :id")
    suspend fun unlink(id: String)

    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun deleteById(id: String)

    @Transaction
    suspend fun deleteAndUnlink(id: String) {
        unlink(id)
        deleteById(id)
    }

    @Query("DELETE FROM tags")
    suspend fun clear()

    @Transaction
    suspend fun replaceAll(tags: List<TagEntity>) {
        clear()
        insertAll(tags)
    }
}

@Dao
interface TransferDao {
    @Query("SELECT * FROM transfers")
    suspend fun all(): List<TransferEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(transfers: List<TransferEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(transfer: TransferEntity)

    @Query("DELETE FROM transfers WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM transfers")
    suspend fun clear()

    @Transaction
    suspend fun replaceAll(transfers: List<TransferEntity>) {
        clear()
        insertAll(transfers)
    }
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM settings WHERE id = 0")
    fun observe(): Flow<SettingsEntity?>

    @Query("SELECT * FROM settings WHERE id = 0")
    suspend fun current(): SettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(settings: SettingsEntity)

    @Query("DELETE FROM settings")
    suspend fun clear()
}

@Dao
interface RoundUpRuleDao {
    @Query("SELECT * FROM round_up_rule WHERE id = 0")
    fun observe(): Flow<RoundUpRuleEntity?>

    @Query("SELECT * FROM round_up_rule WHERE id = 0")
    suspend fun current(): RoundUpRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: RoundUpRuleEntity)

    @Query("DELETE FROM round_up_rule")
    suspend fun clear()
}
