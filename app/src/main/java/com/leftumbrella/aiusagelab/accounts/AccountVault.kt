package com.leftumbrella.aiusagelab.accounts

import android.content.Context
import android.content.Intent
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import androidx.core.net.toUri
import com.leftumbrella.aiusagelab.usage.string
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

// Filter old records before decoding. Only CHATGPT sessions contain Codex credentials.
internal fun decodeAccounts(
    json: String,
    migrate: (List<SavedAccount>, Set<String>) -> Unit,
): List<SavedAccount> {
    val documents = mutableSetOf<String>()
    var legacy = false
    val accounts = Json.parseToJsonElement(json).jsonArray.mapNotNull { element ->
        val account = element.jsonObject
        val session = account.getValue("session").jsonObject
        if ("platform" !in session) return@mapNotNull Json.decodeFromJsonElement<SavedAccount>(account)
        legacy = true
        if (session.string("platform") != "CHATGPT") {
            session.string("reportUri")?.let(documents::add)
            return@mapNotNull null
        }
        val codex = JsonObject(account + ("session" to JsonObject(session - "platform")))
        Json.decodeFromJsonElement<SavedAccount>(codex)
    }
    if (legacy) migrate(accounts, documents)
    return accounts
}

/** All access is serialized by AccountRepository. The file contains only IV + authenticated ciphertext. */
internal class AccountVault(context: Context) : AccountStorage {
    private val file = AtomicFile(File(context.noBackupFilesDir, "accounts.v1"))
    private val resolver = context.contentResolver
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
        return decodeAccounts(plaintext.decodeToString()) { accounts, documents ->
            write(accounts)
            documents.forEach(::release)
        }
    }

    private fun release(source: String) {
        // A provider may already have revoked the grant when a document was removed.
        runCatching { resolver.releasePersistableUriPermission(source.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    override fun write(accounts: List<SavedAccount>) {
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
