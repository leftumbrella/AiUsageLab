package com.leftumbrella.aiusagelab.accounts

import com.leftumbrella.aiusagelab.usage.Issue
import com.leftumbrella.aiusagelab.usage.Platform
import com.leftumbrella.aiusagelab.usage.QuotaWindow
import com.leftumbrella.aiusagelab.usage.Session
import com.leftumbrella.aiusagelab.usage.Usage
import com.leftumbrella.aiusagelab.usage.UsageFailure
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountRepositoryTest {
    private val storage = object : AccountStorage {
        private var json = "[]"
        override fun read(): List<SavedAccount> = Json.decodeFromString(json)
        override fun write(accounts: List<SavedAccount>) {
            json = Json.encodeToString(accounts)
        }
    }
    private val usage = Usage(listOf(QuotaWindow(18_000, 47.0, null)))
    private val chat = Session(Platform.CHATGPT, "test")
    private val gemini = Session(Platform.GEMINI, "SID=example", googleIndex = 3)

    @Test fun automaticRefreshSkipsFreshAndSignedOutAccountsUntilExplicitRetry() = runBlocking {
        var signedOut = true
        val repo = AccountRepository(storage) {
            if (signedOut && it.platform == Platform.GEMINI) throw UsageFailure(Issue.AUTH)
            if (!signedOut && it.platform == Platform.CHATGPT) throw UsageFailure(Issue.NETWORK)
            usage
        }
        repo.load()
        repo.save(null, "个人", chat)
        repo.save(null, "团队", gemini)
        repo.refreshAll(staleOnly = true)
        val initial = repo.state.value
        signedOut = false
        repo.refreshAll(staleOnly = true)
        assertEquals(initial, repo.state.value)
        repo.refreshAll()
        assertEquals(Issue.NETWORK, repo.state.value.accounts.first().issue)
        assertEquals(usage, repo.state.value.accounts.last().usage)
    }

    @Test fun failuresArePerAccountAndRetainOnlyTheirOwnLastSuccess() = runBlocking {
        var offline = false
        val repo = AccountRepository(storage) {
            if (offline || it.platform == Platform.GEMINI) throw UsageFailure(Issue.NETWORK)
            usage
        }
        repo.load()
        repo.save(null, "个人", chat)
        repo.save(null, "个人", gemini)
        repo.refreshAll()
        val before = repo.state.value.accounts
        assertEquals(usage, before.first().usage)
        assertNull(before.last().usage)
        assertEquals(Issue.NETWORK, before.last().issue)
        offline = true
        repo.refreshAll()
        val restored = AccountRepository(storage)
        assertTrue(restored.load())
        assertEquals(before.first().copy(issue = Issue.NETWORK), restored.state.value.accounts.first())
        assertEquals(3, restored.state.value.accounts.last().googleIndex)
    }

    @Test fun lateResponsesCannotOverwriteReplacementOrRestoreDeletedAccount() = runBlocking {
        withTimeout(2500) {
            val started = CompletableDeferred<Unit>()
            val secondStarted = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Usage>()
            val repo = AccountRepository(storage) {
                if (it.secret == "new") usage else {
                    if (it.platform == Platform.CHATGPT) started.complete(Unit) else secondStarted.complete(Unit)
                    reply.await()
                }
            }
            repo.load()
            val id = checkNotNull(repo.save(null, "A", chat))
            val second = checkNotNull(repo.save(null, "C", gemini))
            val old = launch { repo.refreshAll() }
            started.await()
            secondStarted.await()
            assertTrue(repo.delete(second))
            repo.save(id, "B", Session(Platform.CHATGPT, "new"))
            repo.refresh(id)
            reply.complete(Usage(listOf(QuotaWindow(604_800, 12.0, null))))
            old.join()
            assertEquals(usage, repo.state.value.accounts.single().usage)
            assertTrue(repo.delete(id))
            assertTrue(storage.read().isEmpty())
        }
    }
}
