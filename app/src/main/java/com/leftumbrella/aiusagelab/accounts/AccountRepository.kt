package com.leftumbrella.aiusagelab.accounts

import com.leftumbrella.aiusagelab.usage.Issue
import com.leftumbrella.aiusagelab.usage.Platform
import com.leftumbrella.aiusagelab.usage.Session
import com.leftumbrella.aiusagelab.usage.Usage
import com.leftumbrella.aiusagelab.usage.UsageFailure
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

internal const val FRESHNESS_MS = 5 * 60_000L

private val hiddenAntigravityModels = Regex("""\b(?:claude|gpt)\b""", RegexOption.IGNORE_CASE)

@Serializable
internal data class SavedAccount(
    val id: String,
    val name: String,
    val session: Session,
    val usage: Usage? = null,
    val updatedAt: Long? = null,
    val issue: Issue? = null,
)

internal interface AccountStorage {
    fun read(): List<SavedAccount>
    fun write(accounts: List<SavedAccount>)
}

// Only this projection is available to Compose and the widget.
internal data class Account(
    val id: String,
    val name: String,
    val platform: Platform,
    val canRefresh: Boolean,
    val usage: Usage?,
    val updatedAt: Long?,
    val issue: Issue?,
    val refreshing: Boolean,
    val fromCli: Boolean = false,
)

internal data class Dashboard(
    val accounts: List<Account> = emptyList(),
    val loaded: Boolean = false,
    val storageError: Boolean = false,
)

internal class AccountRepository(
    private val storage: AccountStorage,
    private val fetch: suspend (Session) -> Usage,
) {
    // Slow provider requests must never occupy the queue for local edits or deletion.
    private val network = Dispatchers.IO.limitedParallelism(4)
    private val mutex = Mutex()
    private val pending = mutableMapOf<String, Session>()
    private var records = emptyList<SavedAccount>()
    private val mutableState = MutableStateFlow(Dashboard())
    val state = mutableState.asStateFlow()

    suspend fun load(): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (state.value.loaded) return@withLock true
            try {
                records = storage.read()
                publish()
                true
            } catch (_: Exception) {
                mutableState.value = Dashboard(storageError = true)
                false
            }
        }
    }

    // Missing credentials on edit mean "rename"; replacing a session must discard the old balance.
    suspend fun save(
        id: String?, name: String, replacement: Session?, report: Usage? = null,
    ): String? = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!state.value.loaded || name.isBlank()) return@withLock null
            val previous = records.find { it.id == id }
            if (id != null && previous == null) return@withLock null
            val account = if (replacement == null) {
                previous?.copy(name = name.trim()) ?: return@withLock null
            } else {
                if (previous != null && previous.session.platform != replacement.platform) return@withLock null
                if (replacement.platform == Platform.ANTIGRAVITY && report == null) return@withLock null
                val observed = report?.let { it.sourceModifiedAt ?: System.currentTimeMillis() }
                SavedAccount(id ?: UUID.randomUUID().toString(), name.trim(), replacement, report, observed)
            }
            val next = if (id == null) records + account else records.map { if (it.id == id) account else it }
            if (commit(next)) account.id else null
        }
    }

    suspend fun delete(id: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock { state.value.loaded && commit(records.filterNot { it.id == id }) }
    }

    // Never match an existing account by name. The CLI may be signed in to a different Google account.
    suspend fun syncAntigravity(key: String, report: Usage, allowCreate: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!load()) return@withContext false
        mutex.withLock {
            val previous = records.find { it.session.platform == Platform.ANTIGRAVITY && it.session.cliKey == key }
            if (previous == null && !allowCreate) return@withLock false
            val account = previous ?: run {
                val name = generateSequence(1) { it + 1 }
                    .map { if (it == 1) "Antigravity CLI" else "Antigravity CLI $it" }
                    .first { candidate -> records.none { it.name == candidate } }
                SavedAccount(UUID.randomUUID().toString(), name, Session(Platform.ANTIGRAVITY, cliKey = key))
            }
            val fresh = account.copy(usage = report, updatedAt = System.currentTimeMillis(), issue = null)
            commit(if (previous == null) records + fresh else records.map { if (it === previous) fresh else it })
        }
    }

    suspend fun refreshAll(staleOnly: Boolean = false) = coroutineScope {
        if (!load()) return@coroutineScope
        val cutoff = System.currentTimeMillis() - FRESHNESS_MS
        state.value.accounts.forEach { account ->
            if (!account.canRefresh) return@forEach
            if (!staleOnly || account.platform == Platform.ANTIGRAVITY ||
                ((account.updatedAt ?: 0L) <= cutoff && account.issue != Issue.AUTH)
            ) {
                launch { refresh(account.id) }
            }
        }
    }

    suspend fun refresh(id: String) = withContext(network) {
        val session = mutex.withLock {
            val current = records.find { it.id == id }?.session ?: return@withContext
            if (!current.canRefresh || pending[id] === current) return@withContext
            pending[id] = current
            publish()
            current
        }
        try {
            val result = try {
                fetch(session)
            } catch (error: UsageFailure) {
                mutex.withLock { updateIfCurrent(id, session) { it.copy(issue = error.issue) } }
                return@withContext
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                mutex.withLock { updateIfCurrent(id, session) { it.copy(issue = Issue.SERVICE) } }
                return@withContext
            }
            mutex.withLock {
                updateIfCurrent(id, session) {
                    // Reading the same file again is not a new observation.
                    val observed = when {
                        session.platform == Platform.CHATGPT -> System.currentTimeMillis()
                        result.sourceModifiedAt != null -> result.sourceModifiedAt
                        result == it.usage -> it.updatedAt
                        else -> System.currentTimeMillis()
                    }
                    it.copy(usage = result, updatedAt = observed, issue = null)
                }
            }
        } finally {
            withContext(NonCancellable) {
                mutex.withLock {
                    if (pending[id] === session) {
                        pending.remove(id)
                        publish()
                    }
                }
            }
        }
    }

    private fun updateIfCurrent(id: String, session: Session, update: (SavedAccount) -> SavedAccount) {
        // Network work happens outside the lock. A removed or rebound account invalidates that response.
        val current = records.find { it.id == id && it.session === session } ?: return
        val changed = update(current)
        if (changed != current) commit(records.map { if (it === current) changed else it })
    }

    private fun commit(next: List<SavedAccount>): Boolean {
        try {
            storage.write(next)
        } catch (_: Exception) {
            mutableState.value = state.value.copy(storageError = true)
            return false
        }
        records = next
        publish(storageError = false)
        return true
    }

    private fun publish(storageError: Boolean = state.value.loaded && state.value.storageError) {
        val summaries = records.map {
            // Apply the same display rule to cached reports and new readings in both surfaces.
            val usage = it.usage
            val visible = if (it.session.platform == Platform.ANTIGRAVITY && usage != null) {
                usage.copy(windows = usage.windows.filterNot { window ->
                    hiddenAntigravityModels.containsMatchIn(window.modelGroup.orEmpty())
                })
            } else usage
            Account(
                it.id, it.name, it.session.platform, it.session.canRefresh,
                visible, it.updatedAt, it.issue, pending[it.id] === it.session, it.session.cliKey != null,
            )
        }
        mutableState.value = Dashboard(
            summaries.sortedBy { it.issue == Issue.LINK_REPORT },
            loaded = true,
            storageError = storageError,
        )
    }
}
