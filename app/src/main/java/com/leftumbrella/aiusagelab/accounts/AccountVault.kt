package com.leftumbrella.aiusagelab.accounts

import android.content.Context
import android.content.Intent
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import androidx.core.net.toUri
import com.leftumbrella.aiusagelab.usage.Issue
import com.leftumbrella.aiusagelab.usage.Platform
import com.leftumbrella.aiusagelab.usage.Session
import com.leftumbrella.aiusagelab.usage.obj
import com.leftumbrella.aiusagelab.usage.string
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

// A Gemini web session cannot establish an Antigravity identity. Keep only the local alias and ID.
internal fun decodeAccounts(json: String): List<SavedAccount> = Json.parseToJsonElement(json).jsonArray.map {
    val account = it.jsonObject
    if (account.obj("session")?.string("platform") == "GEMINI") {
        SavedAccount(
            id = requireNotNull(account.string("id")),
            name = requireNotNull(account.string("name")),
            session = Session(Platform.ANTIGRAVITY),
            issue = Issue.LINK_REPORT,
        )
    } else Json.decodeFromJsonElement<SavedAccount>(account)
}

/** All access is serialized by AccountRepository. The file contains only IV + authenticated ciphertext. */
internal class AccountVault(context: Context) : AccountStorage {
    private val file = AtomicFile(File(context.noBackupFilesDir, "accounts.v1"))
    private val resolver = context.contentResolver
    private var linked = emptySet<String>()
    private val alias = "aiusagelab.accounts.v1"
    private val keyStore by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    private fun existingKey() = keyStore.getKey(alias, null) as? SecretKey

    private fun newKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val permissions = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        generator.init(
            KeyGenParameterSpec.Builder(alias, permissions)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    override fun read(): List<SavedAccount> {
        if (!file.baseFile.exists()) return emptyList()
        val bytes = file.readFully()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, checkNotNull(existingKey()), GCMParameterSpec(128, bytes, 0, 12))
        val plaintext = cipher.doFinal(bytes, 12, bytes.size - 12)
        return decodeAccounts(plaintext.decodeToString()).also { linked = it.documentUris() }
    }

    private fun List<SavedAccount>.documentUris() = mapNotNull { it.session.reportUri }.toSet()

    private fun release(source: String) {
        // A provider may already have revoked the grant when a document was removed.
        runCatching { resolver.releasePersistableUriPermission(source.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    override fun write(accounts: List<SavedAccount>) {
        val next = accounts.documentUris()
        val added = next - linked
        try {
            for (source in added) {
                resolver.takePersistableUriPermission(source.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            encryptAndWrite(accounts)
        } catch (error: Exception) {
            added.forEach(::release)
            throw error
        }
        (linked - next).forEach(::release)
        linked = next
    }

    private fun encryptAndWrite(accounts: List<SavedAccount>) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, existingKey() ?: newKey())
        check(cipher.iv.size == 12)
        val ciphertext = cipher.doFinal(Json.encodeToString(accounts).encodeToByteArray())
        val stream = file.startWrite()
        try {
            stream.write(cipher.iv)
            stream.write(ciphertext)
            file.finishWrite(stream)
        } catch (error: Exception) {
            file.failWrite(stream)
            throw error
        }
    }
}
