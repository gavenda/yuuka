package dev.gavenda.yuuka.domain

import dev.gavenda.yuuka.data.local.entity.PayeeEntity
import dev.gavenda.yuuka.data.model.Payee
import dev.gavenda.yuuka.data.model.PayeeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PayeesTest {
    private fun entity(
        id: String,
        payee: String,
        kind: String = "expense",
        accountId: String? = "acc_1",
        categoryId: String? = "cat_1",
        notes: String = "",
        usedCount: Int = 1,
        lastUsedAt: String = "2026-12-10T00:00:00Z",
        createdAt: String = "2026-12-01T00:00:00Z",
        updatedAt: String = lastUsedAt,
    ) = PayeeEntity(
        id = id,
        payee = payee,
        kind = kind,
        accountId = accountId,
        accountName = null,
        toAccountId = null,
        toAccountName = null,
        categoryId = categoryId,
        categoryName = null,
        categoryColor = null,
        notes = notes,
        usedCount = usedCount,
        lastUsedAt = lastUsedAt,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

    @Test
    fun mergePayeeHistoryPreservesUnsyncedLocalEntries() {
        val cloud = listOf(entity("p_cloud", "Starbucks", usedCount = 3, lastUsedAt = "2026-12-10T00:00:00Z"))
        val local = listOf(
            entity("p_cloud", "Starbucks", usedCount = 3, lastUsedAt = "2026-12-10T00:00:00Z"),
            entity("p_local", "Jollibee", usedCount = 1, lastUsedAt = "2026-12-15T00:00:00Z"),
        )

        val merged = mergePayeeHistory(cloud, local)
        assertEquals(listOf("Starbucks", "Jollibee"), merged.payees.map { it.payee })
        assertEquals(listOf("p_local"), merged.toUpsert.map { it.id })
        assertTrue(merged.toDeleteIds.isEmpty())
    }

    @Test
    fun mergePayeeHistoryDeduplicatesUnicodeCaseVariantsAndKeepsCanonicalCloudId() {
        val cloud = listOf(
            entity("p_old", "Café", categoryId = "cat_old", usedCount = 2, lastUsedAt = "2026-12-08T00:00:00Z", createdAt = "2026-11-01T00:00:00Z"),
            entity("p_new", "CAFÉ", categoryId = "cat_new", usedCount = 3, lastUsedAt = "2026-12-12T00:00:00Z", createdAt = "2026-12-01T00:00:00Z"),
        )
        val local = listOf(
            entity("p_local", "café", categoryId = "cat_local", usedCount = 6, lastUsedAt = "2026-12-15T00:00:00Z"),
        )

        val merged = mergePayeeHistory(cloud, local)
        assertEquals(1, merged.payees.size)
        val canonical = merged.payees.single()
        // Keeps newest cloud doc's id & createdAt for Firestore isCreatedAtUnchanged()
        assertEquals("p_new", canonical.id)
        assertEquals("2026-12-01T00:00:00Z", canonical.createdAt)
        // Takes newest metadata (from local) and max count (local 6 vs cloud 2+3=5)
        assertEquals("cat_local", canonical.categoryId)
        assertEquals(6, canonical.usedCount)
        assertEquals(listOf("p_old"), merged.toDeleteIds)
        assertEquals(listOf("p_new"), merged.toUpsert.map { it.id })
    }

    @Test
    fun rankPayeesPrioritizesPrefixMatchesAcrossUnicode() {
        val payees = listOf(
            Payee(id = "1", payee = "Super Café", kind = PayeeKind.expense, usedCount = 10, lastUsedAt = "2026-12-15T00:00:00Z"),
            Payee(id = "2", payee = "Café Manila", kind = PayeeKind.expense, usedCount = 2, lastUsedAt = "2026-12-10T00:00:00Z"),
        )
        val ranked = rankPayees(payees, "café")
        assertEquals(listOf("2", "1"), ranked.map { it.id })
    }
}
