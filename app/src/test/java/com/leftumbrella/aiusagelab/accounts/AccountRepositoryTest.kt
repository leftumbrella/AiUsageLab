package com.leftumbrella.aiusagelab.accounts

import com.leftumbrella.aiusagelab.usage.Issue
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
    private val firstSession = Session("test")
    private val secondSession = Session("second")

    @Test fun upgradeRetainsOnlyCodexAccountsAndReleasesOldDocumentsOnce() {
        val old = """[
            {"id":"a","name":"个人","session":{"platform":"CHATGPT","secret":"test","accountId":"team"},
             "usage":{"windows":[{"remainingPercent":47,"durationSeconds":18000,"resetEpochSeconds":null}]},
             "updatedAt":123,"issue":"NETWORK"},
            {"id":"b","name":"旧账号","session":{"platform":"GEMINI","secret":"SID=old","googleIndex":2}},
            {"id":"c","name":"报告","session":{"platform":"ANTIGRAVITY","reportUri":"content://test/report"},
             "issue":"REPORT_FILE"},
            {"id":"d","name":"同步","session":{"platform":"ANTIGRAVITY","cliKey":"old"}},
            {"id":"e","name":"团队","session":{"platform":"CHATGPT","secret":"second"}}
        ]"""
        var saved = ""
        val accounts = decodeAccounts(old) { retained, documents ->
            assertEquals(setOf("content://test/report"), documents)
            saved = Json.encodeToString(retained)
        }
        assertEquals(listOf("a", "e"), accounts.map { it.id })
        val restored = decodeAccounts(saved) { _, _ -> error("Already migrated") }
        assertEquals(listOf("个人", "团队"), restored.map { it.name })
        assertEquals("team", restored.first().session.accountId)
        assertEquals(listOf("test", "second"), restored.map { it.session.secret })
        assertEquals(usage, restored.first().usage)
        assertEquals(123L, restored.first().updatedAt)
        assertEquals(Issue.NETWORK, restored.first().issue)
    }

    @Test fun automaticRefreshSkipsFreshAndSignedOutAccountsUntilExplicitRetry() = runBlocking {
        var signedOut = true
        val repo = AccountRepository(storage) {
            if (signedOut && it.secret == "second") throw UsageFailure(Issue.AUTH)
            if (!signedOut && it.secret == "test") throw UsageFailure(Issue.NETWORK)
            usage
        }
        repo.load()
        repo.save(null, "个人", firstSession)
        repo.save(null, "团队", secondSession)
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
            if (offline || it.secret == "second") throw UsageFailure(Issue.NETWORK)
            usage
        }
        repo.load()
        repo.save(null, "个人", firstSession)
        repo.save(null, "个人", secondSession)
        repo.refreshAll()
        val before = repo.state.value.accounts
        assertEquals(usage, before.first().usage)
        assertNull(before.last().usage)
        assertEquals(Issue.NETWORK, before.last().issue)
        offline = true
        repo.refreshAll()
        val restored = AccountRepository(storage) { usage }
        assertTrue(restored.load())
        assertEquals(before.first().copy(issue = Issue.NETWORK), restored.state.value.accounts.first())
        assertNull(restored.state.value.accounts.last().usage)
    }

    @Test fun lateResponsesCannotOverwriteReplacementOrRestoreDeletedAccount() = runBlocking {
        withTimeout(2500) {
            val started = CompletableDeferred<Unit>()
            val secondStarted = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<Usage>()
            val repo = AccountRepository(storage) {
                if (it.secret == "new") usage else {
                    if (it.secret == "test") started.complete(Unit) else secondStarted.complete(Unit)
                    reply.await()
                }
            }
            repo.load()
            val id = checkNotNull(repo.save(null, "A", firstSession))
            val second = checkNotNull(repo.save(null, "C", secondSession))
            val old = launch { repo.refreshAll() }
            started.await()
            secondStarted.await()
            assertTrue(repo.delete(second))
            repo.save(id, "B", Session("new"))
            repo.refresh(id)
            reply.complete(Usage(listOf(QuotaWindow(604_800, 12.0, null))))
            old.join()
            assertEquals(usage, repo.state.value.accounts.single().usage)
            assertTrue(repo.delete(id))
            assertTrue(storage.read().isEmpty())
        }
    }
}
