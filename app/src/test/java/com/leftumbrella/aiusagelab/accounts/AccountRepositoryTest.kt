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
    private val linked = Session(Platform.ANTIGRAVITY, reportUri = "content://test/work")
    private val secondChat = Session(Platform.CHATGPT, "second")

    @Test fun dashboardHidesClaudeAndGptOnlyForAntigravityIncludingCachedReports() = runBlocking {
        val gemini = QuotaWindow(18000, 55.0, null, "Gemini")
        val gpt = QuotaWindow(604800, 31.0, null, "GPT")
        val report = Usage(listOf(gemini, gpt, gpt.copy(modelGroup = "Claude / GPT")))
        storage.write(listOf(
            SavedAccount("chat", "个人", chat, Usage(listOf(gpt))),
            SavedAccount("agy", "工作", linked, report),
        ))
        val repo = AccountRepository(storage) { report.copy(windows = listOf(gpt.copy(modelGroup = "Claude/GPT"), gemini)) }
        repo.load()
        assertEquals(listOf(gpt), repo.state.value.accounts.first().usage?.windows)
        assertEquals(listOf(gemini), repo.state.value.accounts.last().usage?.windows)
        repo.refresh("agy")
        assertEquals(listOf(gemini), repo.state.value.accounts.last().usage?.windows)
    }

    @Test fun cliSyncUsesIdentityAndDoesNotResurrectRemovedAccounts() = runBlocking {
        val repo = AccountRepository(storage) { usage }
        val first = "a".repeat(64)
        val second = "b".repeat(64)
        repo.load()
        repo.save(null, "Antigravity CLI", chat)
        assertTrue(repo.syncAntigravity(first, usage, allowCreate = true))
        val id = repo.state.value.accounts.last().id
        repo.save(id, "自定义别名", null)
        assertTrue(repo.syncAntigravity(second, usage, allowCreate = true))
        val latest = Usage(listOf(QuotaWindow(604800, 30.0, null, "Gemini")))
        assertTrue(repo.syncAntigravity(first, latest, allowCreate = false))
        val accounts = repo.state.value.accounts
        assertEquals(3, accounts.size)
        assertEquals("自定义别名", accounts[1].name)
        assertEquals(latest, accounts[1].usage)
        assertEquals(usage, accounts[2].usage)
        repo.delete(id)
        assertTrue(!repo.syncAntigravity(first, latest, allowCreate = false))
    }

    @Test fun legacyWebAccountsLoseTheirCookiesAndBalancesWithoutBreakingChatGpt() {
        val accounts = decodeAccounts(
            """[
                {"id":"a","name":"个人","session":{"platform":"CHATGPT","secret":"test","accountId":"team"}},
                {"id":"b","name":"工作","session":{"platform":"GEMINI","secret":"SID=old","googleIndex":2},
                 "usage":{"windows":[{"remainingPercent":54,"durationSeconds":18000,"resetEpochSeconds":null}]},
                 "updatedAt":123}
            ]""",
        )
        assertEquals("team", accounts.first().session.accountId)
        val legacy = accounts.last()
        assertEquals("工作", legacy.name)
        assertEquals(Platform.ANTIGRAVITY, legacy.session.platform)
        assertEquals(Issue.LINK_REPORT, legacy.issue)
        assertNull(legacy.usage)
        assertNull(legacy.updatedAt)
        assertTrue(!Json.encodeToString(accounts).contains("SID=old"))
    }

    @Test fun snapshotsStayStaticAndLinkedReportsKeepTheirSourceTime() = runBlocking {
        var reads = 0
        val imported = usage.copy(sourceModifiedAt = 71L)
        val next = Usage(listOf(QuotaWindow(604800, 24.0, null, "Gemini")), sourceModifiedAt = 95L)
        val repo = AccountRepository(storage) {
            reads++
            if (reads == 3) throw UsageFailure(Issue.REPORT_FILE)
            next
        }
        repo.load()
        repo.save(null, "快照", Session(Platform.ANTIGRAVITY), usage)
        repo.save(null, "同步", linked, imported)
        val initial = repo.state.value.accounts
        repo.refreshAll(staleOnly = true)
        repo.refreshAll()
        assertEquals(2, reads)
        assertEquals(initial.first(), repo.state.value.accounts.first())
        val synced = repo.state.value.accounts.last()
        assertEquals(next, synced.usage)
        assertEquals(95L, synced.updatedAt)
        repo.refreshAll()
        assertEquals(synced.copy(issue = Issue.REPORT_FILE), repo.state.value.accounts.last())
    }

    @Test fun automaticRefreshSkipsFreshAndSignedOutAccountsUntilExplicitRetry() = runBlocking {
        var signedOut = true
        val repo = AccountRepository(storage) {
            if (signedOut && it.secret == "second") throw UsageFailure(Issue.AUTH)
            if (!signedOut && it.secret == "test") throw UsageFailure(Issue.NETWORK)
            usage
        }
        repo.load()
        repo.save(null, "个人", chat)
        repo.save(null, "团队", secondChat)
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
        repo.save(null, "个人", chat)
        repo.save(null, "个人", secondChat)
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
                    if (it.platform == Platform.CHATGPT) started.complete(Unit) else secondStarted.complete(Unit)
                    reply.await()
                }
            }
            repo.load()
            val id = checkNotNull(repo.save(null, "A", chat))
            val second = checkNotNull(repo.save(null, "C", linked, usage))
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
