package dev.gavenda.yuuka.domain

import dev.gavenda.yuuka.data.local.entity.PayeeEntity
import dev.gavenda.yuuka.data.model.Payee
import java.util.Locale

/**
 * Picks the suggestions to offer for what has been typed so far.
 *
 * Prefix matches come first — typing "cor" should offer "Corner Market" before
 * "Tesco Corner" — and ties keep the order the server gave, which is
 * most-used-first. With nothing typed, the most-used entries are the suggestion.
 * Mirrors `src/lib/payees.ts`.
 */
fun rankPayees(all: List<Payee>, typed: String, limit: Int = 8): List<Payee> {
    val query = typed.trim().lowercase(Locale.ROOT)
    if (query.isEmpty()) return all.take(limit)

    fun startsWith(entry: Payee) = entry.payee.lowercase(Locale.ROOT).startsWith(query)

    return all
        .asSequence()
        .filter { it.payee.lowercase(Locale.ROOT).contains(query) }
        .withIndex()
        .sortedWith(compareByDescending<IndexedValue<Payee>> { startsWith(it.value) }.thenBy { it.index })
        .take(limit)
        .map { it.value }
        .toList()
}

/** True when the only match is what has already been typed, so the list is noise. */
fun isExhausted(matches: List<Payee>, typed: String): Boolean {
    val query = typed.trim().lowercase(Locale.ROOT)
    return matches.size == 1 && matches[0].payee.lowercase(Locale.ROOT) == query
}

/** Result of merging cloud and local payee history without dropping unsynced local entries or keeping duplicates. */
data class PayeeMergeResult(
    val payees: List<PayeeEntity>,
    val toUpsert: List<PayeeEntity>,
    val toDeleteIds: List<String>,
)

/**
 * Merges [cloud] and [local] payees by Unicode case-insensitive name:
 * - Preserves locally-remembered payees not yet present in [cloud] (e.g. offline or in-flight writes).
 * - Deduplicates any duplicate rows for the same payee name (summing usage counts and keeping newest metadata).
 * - Preserves the canonical cloud document's `id` and `createdAt` so Firestore's `isCreatedAtUnchanged()` rule holds.
 */
fun mergePayeeHistory(cloud: List<PayeeEntity>, local: List<PayeeEntity>): PayeeMergeResult {
    val cloudByKey = cloud.filter { it.payee.isNotBlank() }.groupBy { it.payee.trim().lowercase(Locale.ROOT) }
    val localByKey = local.filter { it.payee.isNotBlank() }.groupBy { it.payee.trim().lowercase(Locale.ROOT) }
    val allKeys = (cloudByKey.keys + localByKey.keys).toSet()

    val merged = ArrayList<PayeeEntity>(allKeys.size)
    val toUpsert = mutableListOf<PayeeEntity>()
    val toDeleteIds = mutableListOf<String>()

    val newestOrder = compareByDescending<PayeeEntity> { it.lastUsedAt }
        .thenByDescending { it.updatedAt }
        .thenByDescending { it.usedCount }

    for (key in allKeys) {
        val cloudGroup = cloudByKey[key].orEmpty()
        val localGroup = localByKey[key].orEmpty()
        val combined = cloudGroup + localGroup

        val cloudCanonical = cloudGroup.sortedWith(newestOrder).firstOrNull()
        val newest = combined.sortedWith(newestOrder).first()
        val canonicalId = cloudCanonical?.id ?: newest.id
        val createdAt = cloudCanonical?.createdAt?.ifBlank { null }
            ?: combined.map { it.createdAt }.filter { it.isNotBlank() }.minOrNull()
            ?: newest.lastUsedAt

        val cloudCount = cloudGroup.sumOf { it.usedCount.coerceAtLeast(1) }
        val localCount = localGroup.sumOf { it.usedCount.coerceAtLeast(1) }
        val mergedCount = maxOf(cloudCount, localCount).coerceAtLeast(1)

        val result = newest.copy(
            id = canonicalId,
            payee = newest.payee.trim().take(200),
            accountId = newest.accountId?.trim()?.ifBlank { null },
            toAccountId = newest.toAccountId?.trim()?.ifBlank { null },
            categoryId = newest.categoryId?.trim()?.ifBlank { null },
            notes = newest.notes.trim().take(1000),
            usedCount = mergedCount,
            createdAt = createdAt,
        )
        merged += result

        val redundantCloudIds = cloudGroup.map { it.id }.filter { it != canonicalId }
        toDeleteIds += redundantCloudIds

        val needsCloudWrite = cloudCanonical == null ||
            redundantCloudIds.isNotEmpty() ||
            result.payee != cloudCanonical.payee ||
            result.kind != cloudCanonical.kind ||
            result.accountId != cloudCanonical.accountId ||
            result.toAccountId != cloudCanonical.toAccountId ||
            result.categoryId != cloudCanonical.categoryId ||
            result.notes != cloudCanonical.notes ||
            result.usedCount != cloudCanonical.usedCount ||
            result.lastUsedAt != cloudCanonical.lastUsedAt
        if (needsCloudWrite) {
            toUpsert += result
        }
    }

    return PayeeMergeResult(
        payees = merged.sortedWith(compareByDescending<PayeeEntity> { it.usedCount }.thenByDescending { it.lastUsedAt }),
        toUpsert = toUpsert,
        toDeleteIds = toDeleteIds,
    )
}
