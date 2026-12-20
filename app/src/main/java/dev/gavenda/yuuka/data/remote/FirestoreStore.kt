package dev.gavenda.yuuka.data.remote

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.WriteBatch
import com.google.firebase.firestore.firestore
import dev.gavenda.yuuka.auth.AuthManager
import dev.gavenda.yuuka.data.Ids
import dev.gavenda.yuuka.data.local.entity.*
import dev.gavenda.yuuka.data.model.CategoryKind
import dev.gavenda.yuuka.data.model.SystemCategories
import dev.gavenda.yuuka.domain.DEFAULT_CURRENCY
import dev.gavenda.yuuka.domain.PALETTE
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.tasks.await
import java.time.Instant

private const val TAG = "FirestoreStore"

/** Snapshot of all cloud data for one user, ready to hydrate Room. */
data class CloudSnapshot(
    val settings: SettingsEntity,
    val roundUpRule: RoundUpRuleEntity?,
    val accountTypes: List<AccountTypeEntity>,
    val accounts: List<AccountEntity>,
    val categories: List<CategoryEntity>,
    val tags: List<TagEntity>,
    val transactions: List<TransactionEntity>,
    val tagLinks: List<TransactionTagEntity>,
    val budgets: List<BudgetEntity>,
    val incomePlans: List<IncomePlanEntity>,
    val subscriptions: List<SubscriptionEntity>,
    val interestRules: List<InterestRuleEntity>,
    val cashbackRules: List<CashbackRuleEntity>,
    val payees: List<PayeeEntity>,
    val trades: List<TradeEntity>,
    val securities: List<SecurityEntity>,
    val fundProviders: List<FundProviderEntity>,
    val prices: List<StockPriceEntity>,
    val gaps: List<StockPriceGapEntity>,
)

/**
 * Cloud Firestore gateway for Yuuka on the Spark free tier.
 *
 * Every user document lives under `users/{uid}/...` with exact field schemas
 * matching `firestore.rules`. Writes return immediately to callers (Room is
 * updated synchronously first) while Firestore persists and syncs them with
 * its built-in offline queue, reporting in-flight count via [pendingWrites].
 */
class FirestoreStore(private val authManager: AuthManager) {
    private val db: FirebaseFirestore by lazy { Firebase.firestore }

    private val _pendingWrites = MutableStateFlow(0)
    val pendingWrites: StateFlow<Int> = _pendingWrites.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val _rejections = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val rejections: SharedFlow<String> = _rejections.asSharedFlow()

    private fun requireUid(): String =
        authManager.currentUid ?: throw ApiError(401, "Not signed in.")

    private fun userDoc(uid: String): DocumentReference = db.collection("users").document(uid)

    /**
     * Submits a Firestore batch immediately to Firestore's persistent offline queue.
     * The SDK preserves FIFO commit ordering natively without blocking subsequent writes
     * while awaiting server acknowledgement.
     */
    fun commitAsync(build: (uid: String, batch: WriteBatch) -> Unit) {
        val uid = authManager.currentUid ?: return
        _pendingWrites.update { it + 1 }
        _syncing.value = true
        try {
            val batch = db.batch()
            build(uid, batch)
            batch.commit().addOnCompleteListener { task ->
                if (!task.isSuccessful) {
                    val e = task.exception
                    Log.w(TAG, "Firestore write failed", e)
                    _rejections.tryEmit(e?.message ?: "Could not sync change to Firebase.")
                }
                val remaining = _pendingWrites.updateAndGet { (it - 1).coerceAtLeast(0) }
                if (remaining == 0) _syncing.value = false
            }
        } catch (e: Exception) {
            Log.w(TAG, "Firestore write failed", e)
            _rejections.tryEmit(e.message ?: "Could not sync change to Firebase.")
            val remaining = _pendingWrites.updateAndGet { (it - 1).coerceAtLeast(0) }
            if (remaining == 0) _syncing.value = false
        }
    }

    /** Commits a Firestore batch and suspends until acknowledged (used by first-sign-in provisioning). */
    private suspend fun commitSync(build: (uid: String, batch: WriteBatch) -> Unit) {
        val uid = requireUid()
        val batch = db.batch()
        build(uid, batch)
        batch.commit().await()
    }

    /** Clears pending counter on explicit sign-out. */
    fun resetPending() {
        _pendingWrites.value = 0
        _syncing.value = false
    }

    // ------------------------------------------------------------------- pull

    suspend fun pullAll(): CloudSnapshot = apiCall {
        val uid = requireUid()
        val root = userDoc(uid)

        val userSnap = root.get().await()
        if (!userSnap.exists()) {
            val prov = defaultProvision(uid)
            commitSync { u, batch ->
                batch.set(userDoc(u), settingsMap(prov.settings))
                prov.accountTypes.forEach { batch.set(userDoc(u).collection("accountTypes").document(it.id), accountTypeMap(it)) }
                prov.categories.forEach { batch.set(userDoc(u).collection("categories").document(it.id), categoryMap(it)) }
            }
            return@apiCall CloudSnapshot(
                settings = prov.settings,
                roundUpRule = null,
                accountTypes = prov.accountTypes,
                accounts = emptyList(),
                categories = prov.categories,
                tags = emptyList(),
                transactions = emptyList(),
                tagLinks = emptyList(),
                budgets = emptyList(),
                incomePlans = emptyList(),
                subscriptions = emptyList(),
                interestRules = emptyList(),
                cashbackRules = emptyList(),
                payees = emptyList(),
                trades = emptyList(),
                securities = emptyList(),
                fundProviders = emptyList(),
                prices = emptyList(),
                gaps = emptyList(),
            )
        }

        coroutineScope {
            val roundUpDef = async { root.collection("config").document("roundUpRule").get().await() }
            val typesDef = async { root.collection("accountTypes").get().await() }
            val accountsDef = async { root.collection("accounts").get().await() }
            val categoriesDef = async { root.collection("categories").get().await() }
            val tagsDef = async { root.collection("tags").get().await() }
            val txnsDef = async { root.collection("transactions").get().await() }
            val budgetsDef = async { root.collection("budgets").get().await() }
            val plansDef = async { root.collection("incomePlans").get().await() }
            val subsDef = async { root.collection("subscriptions").get().await() }
            val interestDef = async { root.collection("interestRules").get().await() }
            val cashbackDef = async { root.collection("cashbackRules").get().await() }
            val payeesDef = async { root.collection("payees").get().await() }
            val tradesDef = async { root.collection("trades").get().await() }
            val stocksDef = async { root.collection("market").document("stocks").get().await() }
            val fundsDef = async { root.collection("market").document("funds").get().await() }
            val etfsDef = async { root.collection("market").document("etfs").get().await() }
            val provsDef = async { root.collection("market").document("fundProviders").get().await() }

            val settings = parseSettings(userSnap)
            val roundUp = roundUpDef.await().takeIf { it.exists() }?.let(::parseRoundUpRule)
            val accountTypes = typesDef.await().documents.map(::parseAccountType)
            val accounts = accountsDef.await().documents.map(::parseAccount)
            val categories = categoriesDef.await().documents.map(::parseCategory)
            val tags = tagsDef.await().documents.map(::parseTag)

            val parsedTxns = txnsDef.await().documents.map(::parseTransaction)
            val transactions = parsedTxns.map { it.first }
            val tagLinks = parsedTxns.flatMap { (txn, tids) -> tids.map { TransactionTagEntity(txn.id, it) } }

            val budgets = budgetsDef.await().documents.filter { it.getString("month") == null }.map(::parseBudget)
            val incomePlans = plansDef.await().documents.filter { it.getString("month") == null }.map(::parseIncomePlan)
            val subscriptions = subsDef.await().documents.map(::parseSubscription)
            val interestRules = interestDef.await().documents.map(::parseInterestRule)
            val cashbackRules = cashbackDef.await().documents.map(::parseCashbackRule)
            val payees = payeesDef.await().documents.map(::parsePayee)
            val trades = tradesDef.await().documents.map(::parseTrade)

            val securities = parseSecuritiesDoc(stocksDef.await()) +
                parseSecuritiesDoc(fundsDef.await()) +
                parseSecuritiesDoc(etfsDef.await())
            val fundProviders = parseFundProvidersDoc(provsDef.await())

            // Only fetch historical priceHistory docs for held/traded symbols to keep reads tiny (~10 reads).
            val tradedSymbols = trades.map { it.symbol }.distinct()
            val priceResults = tradedSymbols.map { sym ->
                async {
                    val snap = root.collection("priceHistory").document(sym).get().await()
                    parsePriceHistoryDoc(sym, snap)
                }
            }.awaitAll()

            val prices = priceResults.flatMap { it.first }
            val gaps = priceResults.flatMap { it.second }

            CloudSnapshot(
                settings = settings,
                roundUpRule = roundUp,
                accountTypes = accountTypes,
                accounts = accounts,
                categories = categories,
                tags = tags,
                transactions = transactions,
                tagLinks = tagLinks,
                budgets = budgets,
                incomePlans = incomePlans,
                subscriptions = subscriptions,
                interestRules = interestRules,
                cashbackRules = cashbackRules,
                payees = payees,
                trades = trades,
                securities = securities,
                fundProviders = fundProviders,
                prices = prices,
                gaps = gaps,
            )
        }
    }

    /** Fetches a single symbol's price history on demand (e.g., when viewing a holding chart). */
    suspend fun fetchPriceHistory(symbol: String): Pair<List<StockPriceEntity>, List<StockPriceGapEntity>> = apiCall {
        val uid = requireUid()
        val snap = userDoc(uid).collection("priceHistory").document(symbol).get().await()
        parsePriceHistoryDoc(symbol, snap)
    }

    // ------------------------------------------------------------ write helpers

    fun putSettings(batch: WriteBatch, uid: String, entity: SettingsEntity) {
        batch.set(userDoc(uid), settingsMap(entity))
    }

    fun putRoundUpRule(batch: WriteBatch, uid: String, entity: RoundUpRuleEntity) {
        batch.set(userDoc(uid).collection("config").document("roundUpRule"), roundUpRuleMap(entity))
    }

    fun putAccountType(batch: WriteBatch, uid: String, entity: AccountTypeEntity) {
        batch.set(userDoc(uid).collection("accountTypes").document(entity.id), accountTypeMap(entity))
    }

    fun deleteAccountType(batch: WriteBatch, uid: String, id: String) {
        batch.delete(userDoc(uid).collection("accountTypes").document(id))
    }

    fun putAccount(batch: WriteBatch, uid: String, entity: AccountEntity) {
        batch.set(userDoc(uid).collection("accounts").document(entity.id), accountMap(entity))
    }

    fun deleteAccount(batch: WriteBatch, uid: String, id: String) {
        batch.delete(userDoc(uid).collection("accounts").document(id))
    }

    fun putCategory(batch: WriteBatch, uid: String, entity: CategoryEntity) {
        batch.set(userDoc(uid).collection("categories").document(entity.id), categoryMap(entity))
    }

    fun deleteCategory(batch: WriteBatch, uid: String, id: String) {
        batch.delete(userDoc(uid).collection("categories").document(id))
    }

    fun putTag(batch: WriteBatch, uid: String, entity: TagEntity) {
        batch.set(userDoc(uid).collection("tags").document(entity.id), tagMap(entity))
    }

    fun deleteTag(batch: WriteBatch, uid: String, id: String) {
        batch.delete(userDoc(uid).collection("tags").document(id))
    }

    fun putTransaction(batch: WriteBatch, uid: String, entity: TransactionEntity, tagIds: List<String>) {
        batch.set(userDoc(uid).collection("transactions").document(entity.id), transactionMap(entity, tagIds))
    }

    fun deleteTransaction(batch: WriteBatch, uid: String, id: String) {
        batch.delete(userDoc(uid).collection("transactions").document(id))
    }

    fun putBudget(batch: WriteBatch, uid: String, entity: BudgetEntity) {
        batch.set(userDoc(uid).collection("budgets").document(entity.id), budgetMap(entity))
    }

    fun deleteBudget(batch: WriteBatch, uid: String, id: String) {
        batch.delete(userDoc(uid).collection("budgets").document(id))
    }

    fun putIncomePlan(batch: WriteBatch, uid: String, entity: IncomePlanEntity) {
        batch.set(userDoc(uid).collection("incomePlans").document(entity.id), incomePlanMap(entity))
    }

    fun putSubscription(batch: WriteBatch, uid: String, entity: SubscriptionEntity) {
        batch.set(userDoc(uid).collection("subscriptions").document(entity.id), subscriptionMap(entity))
    }

    fun deleteSubscription(batch: WriteBatch, uid: String, id: String) {
        batch.delete(userDoc(uid).collection("subscriptions").document(id))
    }

    fun putInterestRule(batch: WriteBatch, uid: String, entity: InterestRuleEntity) {
        batch.set(userDoc(uid).collection("interestRules").document(entity.id), interestRuleMap(entity))
    }

    fun deleteInterestRule(batch: WriteBatch, uid: String, id: String) {
        batch.delete(userDoc(uid).collection("interestRules").document(id))
    }

    fun putCashbackRule(batch: WriteBatch, uid: String, entity: CashbackRuleEntity) {
        batch.set(userDoc(uid).collection("cashbackRules").document(entity.id), cashbackRuleMap(entity))
    }

    fun deleteCashbackRule(batch: WriteBatch, uid: String, id: String) {
        batch.delete(userDoc(uid).collection("cashbackRules").document(id))
    }

    fun putPayee(batch: WriteBatch, uid: String, entity: PayeeEntity) {
        batch.set(userDoc(uid).collection("payees").document(entity.id), payeeMap(entity))
    }

    fun deletePayee(batch: WriteBatch, uid: String, id: String) {
        batch.delete(userDoc(uid).collection("payees").document(id))
    }

    fun putTrade(batch: WriteBatch, uid: String, entity: TradeEntity) {
        batch.set(userDoc(uid).collection("trades").document(entity.id), tradeMap(entity))
    }

    fun deleteTrade(batch: WriteBatch, uid: String, id: String) {
        batch.delete(userDoc(uid).collection("trades").document(id))
    }

    suspend fun putMarketSecurities(docId: String, items: List<SecurityEntity>) {
        val uid = requireUid()
        val now = Instant.now().toString()
        val list = items.map { s ->
            mapOf(
                "symbol" to s.symbol,
                "name" to s.name,
                "priceE4" to s.price,
                "changeBp" to s.changeBp,
                "asOf" to s.asOf,
                "updatedAt" to s.updatedAt.ifBlank { now },
                "logoUrl" to s.logoUrl,
                "logoCheckedAt" to s.logoCheckedAt,
                "kind" to s.kind,
                "provider" to s.provider,
                "providerId" to s.providerId,
                "classification" to s.classification,
                "currency" to s.currency,
                "exchange" to s.exchange,
            )
        }
        userDoc(uid).collection("market").document(docId)
            .set(mapOf("items" to list, "updatedAt" to now))
            .await()
    }

    suspend fun putFundProviders(providers: List<FundProviderEntity>) {
        val uid = requireUid()
        val now = Instant.now().toString()
        val list = providers.map { p ->
            mapOf("id" to p.id, "name" to p.name, "checkedAt" to p.checkedAt)
        }
        userDoc(uid).collection("market").document("fundProviders")
            .set(mapOf("items" to list, "updatedAt" to now))
            .await()
    }

    suspend fun putPriceHistory(symbol: String, prices: List<StockPriceEntity>, gaps: List<StockPriceGapEntity>) {
        val uid = requireUid()
        val now = Instant.now().toString()
        val priceMap = prices.associate { it.day to it.close }
        val gapList = gaps.map { it.day }.distinct().sorted()
        userDoc(uid).collection("priceHistory").document(symbol)
            .set(mapOf("prices" to priceMap, "gaps" to gapList, "updatedAt" to now))
            .await()
    }

    // ------------------------------------------------------------- serializers

    private fun settingsMap(s: SettingsEntity): Map<String, Any?> = mapOf(
        "displayCurrency" to s.displayCurrency,
        "defaultAccountId" to s.defaultAccountId,
        "createdAt" to s.createdAt,
        "updatedAt" to s.updatedAt,
    )

    private fun roundUpRuleMap(r: RoundUpRuleEntity): Map<String, Any?> = mapOf(
        "enabled" to r.enabled,
        "roundTo" to r.roundTo,
        "destinationAccountId" to r.destinationAccountId,
        "categoryId" to r.categoryId,
        "createdAt" to r.createdAt,
        "updatedAt" to r.updatedAt,
    )

    private fun accountTypeMap(t: AccountTypeEntity): Map<String, Any?> = mapOf(
        "name" to t.name,
        "sortOrder" to t.sortOrder,
        "archived" to t.archived,
        "createdAt" to t.createdAt,
        "updatedAt" to t.updatedAt,
    )

    private fun accountMap(a: AccountEntity): Map<String, Any?> = mapOf(
        "name" to a.name,
        "typeId" to a.typeId,
        "currency" to a.currency,
        "logoUrl" to a.logoUrl,
        "logoInvertDark" to a.logoInvertDark,
        "bank" to a.bank,
        "roundUpSource" to a.roundUpSource,
        "startingBalance" to a.startingBalance,
        "archived" to a.archived,
        "createdAt" to a.createdAt,
        "updatedAt" to a.updatedAt,
    )

    private fun categoryMap(c: CategoryEntity): Map<String, Any?> = mapOf(
        "name" to c.name,
        "kind" to c.kind,
        "color" to c.color,
        "sortOrder" to c.sortOrder,
        "archived" to c.archived,
        "parentId" to c.parentId,
        "system" to c.system,
        "createdAt" to c.createdAt,
        "updatedAt" to c.updatedAt,
    )

    private fun tagMap(t: TagEntity): Map<String, Any?> = mapOf(
        "name" to t.name,
        "color" to t.color,
        "createdAt" to t.createdAt,
        "updatedAt" to t.updatedAt,
    )

    private fun transactionMap(t: TransactionEntity, tagIds: List<String>): Map<String, Any?> = mapOf(
        "accountId" to t.accountId,
        "categoryId" to t.categoryId,
        "amount" to t.amount,
        "occurredOn" to if (t.source == "subscription" || t.source == "interest") t.occurredOn.take(10) else t.occurredOn,
        "payee" to t.payee,
        "notes" to t.notes,
        "transferId" to t.transferId,
        "feeTransferId" to t.feeTransferId,
        "source" to t.source,
        "tagIds" to tagIds.distinct().take(10),
        "createdAt" to t.createdAt,
        "updatedAt" to t.updatedAt,
    )

    private fun budgetMap(b: BudgetEntity): Map<String, Any?> = mapOf(
        "categoryId" to b.categoryId,
        "amount" to if (b.percentBp != null) 0L else b.amount,
        "percentBp" to b.percentBp,
        "createdAt" to b.createdAt,
        "updatedAt" to b.updatedAt,
    )

    private fun incomePlanMap(p: IncomePlanEntity): Map<String, Any?> = mapOf(
        "amount" to p.amount,
        "mode" to p.mode,
        "grossAmount" to if (p.mode == "gross") p.grossAmount else null,
        "createdAt" to p.createdAt,
        "updatedAt" to p.updatedAt,
    )

    private fun subscriptionMap(s: SubscriptionEntity): Map<String, Any?> = mapOf(
        "accountId" to s.accountId,
        "categoryId" to s.categoryId,
        "amount" to s.amount,
        "payee" to s.payee,
        "notes" to s.notes,
        "startOn" to s.startOn,
        "dayOfMonth" to s.dayOfMonth,
        "nextRunOn" to s.nextRunOn,
        "lastRunOn" to s.lastRunOn,
        "enabled" to s.enabled,
        "createdAt" to s.createdAt,
        "updatedAt" to s.updatedAt,
    )

    private fun interestRuleMap(r: InterestRuleEntity): Map<String, Any?> = mapOf(
        "accountId" to r.accountId,
        "categoryId" to r.categoryId,
        "annualRateBp" to r.annualRateBp,
        "frequency" to r.frequency,
        "withholdingTaxBp" to r.withholdingTaxBp,
        "balanceCap" to r.balanceCap,
        "startOn" to r.startOn,
        "dayOfMonth" to r.dayOfMonth,
        "nextRunOn" to r.nextRunOn,
        "lastRunOn" to r.lastRunOn,
        "enabled" to r.enabled,
        "createdAt" to r.createdAt,
        "updatedAt" to r.updatedAt,
    )

    private fun cashbackRuleMap(r: CashbackRuleEntity): Map<String, Any?> = mapOf(
        "accountId" to r.accountId,
        "categoryId" to r.categoryId,
        "rateBp" to r.rateBp,
        "monthlyCap" to r.monthlyCap,
        "enabled" to r.enabled,
        "createdAt" to r.createdAt,
        "updatedAt" to r.updatedAt,
    )

    private fun payeeMap(p: PayeeEntity): Map<String, Any?> = mapOf(
        "payee" to p.payee,
        "kind" to p.kind,
        "accountId" to p.accountId,
        "toAccountId" to p.toAccountId,
        "categoryId" to p.categoryId,
        "notes" to p.notes,
        "usedCount" to p.usedCount.coerceAtLeast(1),
        "lastUsedAt" to p.lastUsedAt,
        "createdAt" to p.createdAt.ifBlank { p.lastUsedAt },
        "updatedAt" to p.updatedAt.ifBlank { p.lastUsedAt },
    )

    private fun tradeMap(t: TradeEntity): Map<String, Any?> = mapOf(
        "accountId" to t.accountId,
        "symbol" to t.symbol,
        "kind" to t.kind,
        "occurredOn" to t.occurredOn,
        "unitsE4" to t.units,
        "priceE4" to t.price,
        "gross" to t.gross,
        "fees" to t.fees,
        "transactionId" to t.transactionId,
        "createdAt" to t.createdAt,
        "updatedAt" to t.updatedAt,
    )

    // --------------------------------------------------------------- parsers

    private fun parseSettings(doc: DocumentSnapshot): SettingsEntity = SettingsEntity(
        id = 0,
        displayCurrency = doc.getString("displayCurrency") ?: "PHP",
        defaultAccountId = doc.getString("defaultAccountId"),
        createdAt = doc.getString("createdAt") ?: "",
        updatedAt = doc.getString("updatedAt") ?: "",
    )

    private fun parseRoundUpRule(doc: DocumentSnapshot): RoundUpRuleEntity = RoundUpRuleEntity(
        id = 0,
        enabled = doc.getBoolean("enabled") ?: false,
        roundTo = doc.getLong("roundTo") ?: 1000L,
        destinationAccountId = doc.getString("destinationAccountId"),
        categoryId = doc.getString("categoryId"),
        createdAt = doc.getString("createdAt"),
        updatedAt = doc.getString("updatedAt"),
    )

    private fun parseAccountType(doc: DocumentSnapshot): AccountTypeEntity = AccountTypeEntity(
        id = doc.id,
        name = doc.getString("name") ?: "",
        sortOrder = (doc.getLong("sortOrder") ?: 0L).toInt(),
        archived = doc.getBoolean("archived") ?: false,
        createdAt = doc.getString("createdAt") ?: "",
        updatedAt = doc.getString("updatedAt") ?: "",
    )

    private fun parseAccount(doc: DocumentSnapshot): AccountEntity = AccountEntity(
        id = doc.id,
        name = doc.getString("name") ?: "",
        typeId = doc.getString("typeId") ?: "",
        currency = doc.getString("currency") ?: "PHP",
        logoUrl = doc.getString("logoUrl"),
        logoInvertDark = doc.getBoolean("logoInvertDark") ?: false,
        bank = doc.getString("bank"),
        roundUpSource = doc.getBoolean("roundUpSource") ?: false,
        startingBalance = doc.getLong("startingBalance") ?: 0L,
        archived = doc.getBoolean("archived") ?: false,
        createdAt = doc.getString("createdAt") ?: "",
        updatedAt = doc.getString("updatedAt") ?: "",
    )

    private fun parseCategory(doc: DocumentSnapshot): CategoryEntity = CategoryEntity(
        id = doc.id,
        name = doc.getString("name") ?: "",
        kind = doc.getString("kind") ?: "expense",
        color = doc.getString("color") ?: "#64748b",
        sortOrder = (doc.getLong("sortOrder") ?: 0L).toInt(),
        archived = doc.getBoolean("archived") ?: false,
        parentId = doc.getString("parentId"),
        createdAt = doc.getString("createdAt") ?: "",
        updatedAt = doc.getString("updatedAt") ?: "",
        system = doc.getString("system"),
    )

    private fun parseTag(doc: DocumentSnapshot): TagEntity = TagEntity(
        id = doc.id,
        name = doc.getString("name") ?: "",
        color = doc.getString("color") ?: "#64748b",
        createdAt = doc.getString("createdAt") ?: "",
        updatedAt = doc.getString("updatedAt") ?: "",
    )

    /** Reads unified `occurredOn`, while staying compatible with legacy docs that split `occurredTime`. */
    private fun parseOccurrence(doc: DocumentSnapshot): String {
        val raw = doc.getString("occurredOn") ?: ""
        val time = doc.getString("occurredTime")
        return if ('T' in raw || time.isNullOrBlank()) raw else "${raw}T$time"
    }

    private fun parseTransaction(doc: DocumentSnapshot): Pair<TransactionEntity, List<String>> {
        val source = doc.getString("source") ?: "manual"
        val rawTags = (doc.get("tagIds") as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
        val entity = TransactionEntity(
            id = doc.id,
            accountId = doc.getString("accountId") ?: "",
            categoryId = doc.getString("categoryId"),
            amount = doc.getLong("amount") ?: 0L,
            occurredOn = parseOccurrence(doc),
            payee = doc.getString("payee") ?: "",
            notes = doc.getString("notes") ?: "",
            transferId = doc.getString("transferId"),
            feeTransferId = doc.getString("feeTransferId"),
            source = source,
            createdAt = doc.getString("createdAt") ?: "",
            updatedAt = doc.getString("updatedAt") ?: "",
        )
        return entity to rawTags
    }

    private fun parseBudget(doc: DocumentSnapshot): BudgetEntity = BudgetEntity(
        id = doc.id,
        categoryId = doc.getString("categoryId") ?: "",
        amount = doc.getLong("amount") ?: 0L,
        percentBp = doc.getLong("percentBp")?.toInt(),
        createdAt = doc.getString("createdAt") ?: "",
        updatedAt = doc.getString("updatedAt") ?: "",
    )

    private fun parseIncomePlan(doc: DocumentSnapshot): IncomePlanEntity = IncomePlanEntity(
        id = doc.id,
        amount = doc.getLong("amount") ?: 0L,
        mode = doc.getString("mode") ?: "fixed",
        grossAmount = doc.getLong("grossAmount"),
        createdAt = doc.getString("createdAt") ?: "",
        updatedAt = doc.getString("updatedAt") ?: "",
    )

    private fun parseSubscription(doc: DocumentSnapshot): SubscriptionEntity = SubscriptionEntity(
        id = doc.id,
        accountId = doc.getString("accountId") ?: "",
        categoryId = doc.getString("categoryId"),
        amount = doc.getLong("amount") ?: 0L,
        payee = doc.getString("payee") ?: "",
        notes = doc.getString("notes") ?: "",
        startOn = doc.getString("startOn") ?: "",
        dayOfMonth = (doc.getLong("dayOfMonth") ?: 1L).toInt(),
        nextRunOn = doc.getString("nextRunOn") ?: "",
        lastRunOn = doc.getString("lastRunOn"),
        enabled = doc.getBoolean("enabled") ?: true,
        createdAt = doc.getString("createdAt") ?: "",
        updatedAt = doc.getString("updatedAt") ?: "",
    )

    private fun parseInterestRule(doc: DocumentSnapshot): InterestRuleEntity = InterestRuleEntity(
        id = doc.id,
        accountId = doc.getString("accountId") ?: "",
        categoryId = doc.getString("categoryId"),
        annualRateBp = (doc.getLong("annualRateBp") ?: 0L).toInt(),
        frequency = doc.getString("frequency") ?: "monthly",
        withholdingTaxBp = (doc.getLong("withholdingTaxBp") ?: 0L).toInt(),
        balanceCap = doc.getLong("balanceCap"),
        startOn = doc.getString("startOn") ?: "",
        dayOfMonth = (doc.getLong("dayOfMonth") ?: 1L).toInt(),
        nextRunOn = doc.getString("nextRunOn") ?: "",
        lastRunOn = doc.getString("lastRunOn"),
        enabled = doc.getBoolean("enabled") ?: true,
        createdAt = doc.getString("createdAt") ?: "",
        updatedAt = doc.getString("updatedAt") ?: "",
    )

    private fun parseCashbackRule(doc: DocumentSnapshot): CashbackRuleEntity = CashbackRuleEntity(
        id = doc.id,
        accountId = doc.getString("accountId") ?: "",
        categoryId = doc.getString("categoryId"),
        rateBp = (doc.getLong("rateBp") ?: 0L).toInt(),
        monthlyCap = doc.getLong("monthlyCap"),
        enabled = doc.getBoolean("enabled") ?: true,
        createdAt = doc.getString("createdAt") ?: "",
        updatedAt = doc.getString("updatedAt") ?: "",
    )

    private fun parsePayee(doc: DocumentSnapshot): PayeeEntity = PayeeEntity(
        id = doc.id,
        payee = doc.getString("payee") ?: "",
        kind = doc.getString("kind") ?: "expense",
        accountId = doc.getString("accountId"),
        toAccountId = doc.getString("toAccountId"),
        categoryId = doc.getString("categoryId"),
        notes = doc.getString("notes") ?: "",
        usedCount = (doc.getLong("usedCount") ?: 1L).toInt(),
        lastUsedAt = doc.getString("lastUsedAt") ?: "",
        createdAt = doc.getString("createdAt") ?: "",
        updatedAt = doc.getString("updatedAt") ?: "",
    )

    private fun parseTrade(doc: DocumentSnapshot): TradeEntity = TradeEntity(
        id = doc.id,
        accountId = doc.getString("accountId") ?: "",
        symbol = doc.getString("symbol") ?: "",
        kind = doc.getString("kind") ?: "buy",
        occurredOn = parseOccurrence(doc),
        units = doc.getLong("unitsE4") ?: 0L,
        price = doc.getLong("priceE4") ?: 0L,
        gross = doc.getLong("gross"),
        fees = doc.getLong("fees") ?: 0L,
        transactionId = doc.getString("transactionId") ?: "",
        createdAt = doc.getString("createdAt") ?: "",
        updatedAt = doc.getString("updatedAt") ?: "",
    )

    @Suppress("UNCHECKED_CAST")
    private fun parseSecuritiesDoc(doc: DocumentSnapshot): List<SecurityEntity> {
        if (!doc.exists()) return emptyList()
        val raw = doc.get("items") as? List<Map<String, Any?>> ?: return emptyList()
        return raw.mapNotNull { m ->
            val sym = m["symbol"] as? String ?: return@mapNotNull null
            SecurityEntity(
                symbol = sym,
                name = m["name"] as? String ?: sym,
                price = (m["priceE4"] as? Number)?.toLong() ?: 0L,
                changeBp = (m["changeBp"] as? Number)?.toLong(),
                asOf = m["asOf"] as? String ?: "",
                logoUrl = m["logoUrl"] as? String,
                kind = m["kind"] as? String ?: "stock",
                provider = m["provider"] as? String,
                providerId = (m["providerId"] as? Number)?.toInt(),
                classification = m["classification"] as? String,
                currency = m["currency"] as? String ?: "PHP",
                exchange = m["exchange"] as? String,
                logoCheckedAt = m["logoCheckedAt"] as? String,
                updatedAt = m["updatedAt"] as? String ?: "",
            )
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun parseFundProvidersDoc(doc: DocumentSnapshot): List<FundProviderEntity> {
        if (!doc.exists()) return emptyList()
        val raw = doc.get("items") as? List<Map<String, Any?>> ?: return emptyList()
        return raw.mapNotNull { m ->
            val id = (m["id"] as? Number)?.toInt() ?: return@mapNotNull null
            val name = m["name"] as? String ?: return@mapNotNull null
            FundProviderEntity(id = id, name = name, checkedAt = m["checkedAt"] as? String)
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun parsePriceHistoryDoc(symbol: String, doc: DocumentSnapshot): Pair<List<StockPriceEntity>, List<StockPriceGapEntity>> {
        if (!doc.exists()) return emptyList<StockPriceEntity>() to emptyList()
        val rawPrices = doc.get("prices") as? Map<String, Any?> ?: emptyMap()
        val prices = rawPrices.entries.mapNotNull { (day, value) ->
            val close = (value as? Number)?.toLong() ?: return@mapNotNull null
            StockPriceEntity(symbol, day, close)
        }
        val rawGaps = doc.get("gaps") as? List<*> ?: emptyList<Any>()
        val gaps = rawGaps.mapNotNull { day -> (day as? String)?.let { StockPriceGapEntity(symbol, it) } }
        return prices to gaps
    }

    private data class DefaultProvision(
        val settings: SettingsEntity,
        val accountTypes: List<AccountTypeEntity>,
        val categories: List<CategoryEntity>,
    )

    private fun defaultProvision(uid: String, now: String = Instant.now().toString()): DefaultProvision {
        val settings = SettingsEntity(0, DEFAULT_CURRENCY, null, now, now)
        val types = listOf("Checking", "Savings", "Cash", "Credit Card", "Investment", "Loan").mapIndexed { idx, name ->
            AccountTypeEntity(Ids.stable(Ids.ACCOUNT_TYPE, uid, name), name, idx, false, now, now)
        }
        data class CatDef(val name: String, val kind: CategoryKind, val color: String, val sortOrder: Int, val children: List<String> = emptyList(), val system: String? = null)
        val defs = listOf(
            CatDef("Rent", CategoryKind.expense, PALETTE[0].light, 0),
            CatDef("Groceries", CategoryKind.expense, PALETTE[1].light, 1, listOf("Supermarket", "Market")),
            CatDef("Utilities", CategoryKind.expense, PALETTE[2].light, 2, listOf("Electricity", "Water", "Internet")),
            CatDef("Transport", CategoryKind.expense, PALETTE[3].light, 3, listOf("Fuel", "Fares")),
            CatDef("Dining Out", CategoryKind.expense, PALETTE[4].light, 4),
            CatDef("Health", CategoryKind.expense, PALETTE[5].light, 5),
            CatDef("Entertainment", CategoryKind.expense, PALETTE[6].light, 6),
            CatDef("Miscellaneous", CategoryKind.expense, PALETTE[7].light, 7),
            CatDef("Salary", CategoryKind.income, PALETTE[0].light, 0),
            CatDef("Interest", CategoryKind.income, PALETTE[1].light, 1),
            CatDef("Investments", CategoryKind.income, PALETTE[5].light, 2, system = SystemCategories.INVESTMENT_INCOME),
            CatDef("Cashflow", CategoryKind.transfer, PALETTE[6].light, 0, listOf("Savings", "Debt Repayment")),
            CatDef("Investments", CategoryKind.transfer, PALETTE[0].light, 1, system = SystemCategories.INVESTMENTS),
        )
        val categories = buildList {
            for (def in defs) {
                val parentId = Ids.stable(Ids.CATEGORY, uid, def.kind.name, def.name)
                add(CategoryEntity(parentId, def.name, def.kind.name, def.color, def.sortOrder, false, null, now, now, def.system))
                def.children.forEachIndexed { childIdx, childName ->
                    add(CategoryEntity(Ids.stable(Ids.CATEGORY, uid, def.kind.name, def.name, childName), childName, def.kind.name, def.color, childIdx, false, parentId, now, now, null))
                }
            }
        }
        return DefaultProvision(settings, types, categories)
    }
}
