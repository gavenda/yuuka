package dev.gavenda.yuuka.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.UUID

/**
 * Generates prefixed, URL-safe identifiers (`txn_9f1c…`) matching the original
 * server shape, plus deterministic [stableId] hashes for idempotent subscription
 * postings and first-time provisioning.
 */
object Ids {
    const val ACCOUNT = "acc"
    const val ACCOUNT_TYPE = "atp"
    const val CATEGORY = "cat"
    const val TAG = "tag"
    const val TRANSACTION = "txn"
    const val TRANSFER = "tfr"
    const val SUBSCRIPTION = "sub"
    const val INTEREST_RULE = "int"
    const val CASHBACK_RULE = "cbk"
    const val BUDGET = "bdg"
    const val INCOME_PLAN = "inc"
    const val PAYEE = "pye"
    const val TRADE = "trd"

    /** A new random id of this kind, e.g. `txn_9f1c…`. */
    fun new(prefix: String): String = "${prefix}_${UUID.randomUUID().toString().replace("-", "")}"

    /**
     * Deterministic id derived from SHA-256 of JSON-encoded [parts], identical to
     * the original `stableId` helper so automated subscription runs and provisioning
     * are strictly idempotent across retries and devices.
     */
    fun stable(prefix: String, vararg parts: String): String {
        val payload = Json.encodeToString(parts.toList())
        val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return "${prefix}_${hex.take(24)}"
    }
}
