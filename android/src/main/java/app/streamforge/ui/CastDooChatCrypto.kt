package app.streamforge.ui

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Client-side encryption for CastDoo chat.
 * The relay receives only ciphertext. Each direct/group-key envelope uses a fresh
 * ephemeral P-256 ECDH key and AES-256-GCM. Identity private material is encrypted
 * at rest with an Android Keystore AES key.
 */
internal object CastDooChatCrypto {
    private const val PREFS = "castdoo_chat_crypto"
    private const val MASTER_ALIAS = "castdoo.chat.local.master.v1"
    private const val IDENTITY_ALIAS = "identity_private_v1"
    private const val GROUP_PREFIX = "group_key_"
    private const val AAD_PREFIX = "CastDoo-E2EE-v1|"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun masterKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(MASTER_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                MASTER_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun sealLocal(bytes: ByteArray): Pair<String, String> {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, masterKey())
        val encrypted = cipher.doFinal(bytes)
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) to
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    private fun openLocal(iv: String, encrypted: String): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        return cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP))
    }
    fun encryptLocalText(value: String): String {
        val (iv, encrypted) = sealLocal(value.toByteArray(Charsets.UTF_8))
        return JSONObject().put("iv", iv).put("data", encrypted).toString()
    }

    fun decryptLocalText(value: String?): String? {
        if (value.isNullOrBlank()) return null
        return runCatching {
            val packet = JSONObject(value)
            String(openLocal(packet.getString("iv"), packet.getString("data")), Charsets.UTF_8)
        }.getOrNull()
    }

    @Synchronized
    private fun identityPair(context: Context): KeyPair {
        val p = prefs(context)
        val publicEncoded = p.getString("identity_public", null)
        val privateIv = p.getString("identity_private_iv", null)
        val privateCipher = p.getString("identity_private_cipher", null)
        if (!publicEncoded.isNullOrBlank() && !privateIv.isNullOrBlank() && !privateCipher.isNullOrBlank()) {
            val privateBytes = openLocal(privateIv, privateCipher)
            val factory = KeyFactory.getInstance("EC")
            return KeyPair(
                factory.generatePublic(X509EncodedKeySpec(Base64.decode(publicEncoded, Base64.NO_WRAP))),
                factory.generatePrivate(PKCS8EncodedKeySpec(privateBytes))
            )
        }
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"))
        val pair = generator.generateKeyPair()
        val (iv, encrypted) = sealLocal(pair.private.encoded)
        p.edit()
            .putString("identity_public", Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP))
            .putString("identity_private_iv", iv)
            .putString("identity_private_cipher", encrypted)
            .apply()
        return pair
    }

    fun publicKey(context: Context): String =
        Base64.encodeToString(identityPair(context).public.encoded, Base64.NO_WRAP)

    // Trust on first use, then reject silent key replacement for an existing contact.
    fun pinPeerKey(context: Context, profileId: String, encodedPublicKey: String): Boolean {
        val fingerprint = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(Base64.decode(encodedPublicKey, Base64.NO_WRAP)),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val key = "peer_fingerprint_" + profileId
        val existing = prefs(context).getString(key, null)
        if (existing == null) {
            prefs(context).edit()
                .putString(key, fingerprint)
                .putString("peer_public_key_" + profileId, encodedPublicKey)
                .apply()
            return true
        }
        val matches = existing == fingerprint
        if (matches) {
            // Public keys are not secret. Cache the already-pinned key so every
            // outgoing message does not need another relay round-trip.
            prefs(context).edit().putString("peer_public_key_" + profileId, encodedPublicKey).apply()
        }
        return matches
    }

    fun cachedPeerPublicKey(context: Context, profileId: String): String? =
        prefs(context).getString("peer_public_key_" + profileId, null)

    private fun hkdf(secret: ByteArray, salt: ByteArray, info: ByteArray, size: Int): ByteArray {
        val extract = Mac.getInstance("HmacSHA256")
        extract.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = extract.doFinal(secret)
        val expand = Mac.getInstance("HmacSHA256")
        expand.init(SecretKeySpec(prk, "HmacSHA256"))
        val input = info + byteArrayOf(1)
        return expand.doFinal(input).copyOf(size)
    }

    private fun sharedSecret(privateKey: java.security.PrivateKey, publicKey: java.security.PublicKey): ByteArray {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(publicKey, true)
        return agreement.generateSecret()
    }

    fun encryptFor(recipientPublicKey: String, recipientProfileId: String, plainText: String): JSONObject {
        val recipient = KeyFactory.getInstance("EC").generatePublic(
            X509EncodedKeySpec(Base64.decode(recipientPublicKey, Base64.NO_WRAP))
        )
        val ephemeralGenerator = KeyPairGenerator.getInstance("EC")
        ephemeralGenerator.initialize(ECGenParameterSpec("secp256r1"))
        val ephemeral = ephemeralGenerator.generateKeyPair()
        val shared = sharedSecret(ephemeral.private, recipient)
        val salt = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
        val info = (AAD_PREFIX + recipientProfileId).toByteArray(Charsets.UTF_8)
        val keyBytes = hkdf(shared, salt, info, 32)
        val nonce = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(info)
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("v", 1)
            .put("ephemeralPublicKey", Base64.encodeToString(ephemeral.public.encoded, Base64.NO_WRAP))
            .put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .put("nonce", Base64.encodeToString(nonce, Base64.NO_WRAP))
            .put("ciphertext", Base64.encodeToString(encrypted, Base64.NO_WRAP))
    }

    fun decryptFor(context: Context, recipientProfileId: String, envelope: JSONObject): String {
        require(envelope.optInt("v", 1) == 1) { "Unsupported encrypted message version" }
        val ephemeral = KeyFactory.getInstance("EC").generatePublic(
            X509EncodedKeySpec(Base64.decode(envelope.getString("ephemeralPublicKey"), Base64.NO_WRAP))
        )
        val shared = sharedSecret(identityPair(context).private, ephemeral)
        val salt = Base64.decode(envelope.getString("salt"), Base64.NO_WRAP)
        val nonce = Base64.decode(envelope.getString("nonce"), Base64.NO_WRAP)
        val info = (AAD_PREFIX + recipientProfileId).toByteArray(Charsets.UTF_8)
        val keyBytes = hkdf(shared, salt, info, 32)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(info)
        return String(cipher.doFinal(Base64.decode(envelope.getString("ciphertext"), Base64.NO_WRAP)), Charsets.UTF_8)
    }

    fun newGroupKey(): ByteArray = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }

    fun saveGroupKey(context: Context, groupId: String, key: ByteArray) {
        val (iv, encrypted) = sealLocal(key)
        prefs(context).edit().putString(GROUP_PREFIX + groupId + "_iv", iv)
            .putString(GROUP_PREFIX + groupId, encrypted).apply()
    }

    fun saveGroupKeyDurably(context: Context, groupId: String, key: ByteArray): Boolean {
        val (iv, encrypted) = sealLocal(key)
        return prefs(context).edit().putString(GROUP_PREFIX + groupId + "_iv", iv)
            .putString(GROUP_PREFIX + groupId, encrypted).commit()
    }

    fun groupKey(context: Context, groupId: String): ByteArray? {
        val p = prefs(context)
        val iv = p.getString(GROUP_PREFIX + groupId + "_iv", null) ?: return null
        val encrypted = p.getString(GROUP_PREFIX + groupId, null) ?: return null
        return runCatching { openLocal(iv, encrypted) }.getOrNull()
    }

    fun encryptGroup(groupId: String, groupKey: ByteArray, plainText: String): JSONObject {
        val nonce = ByteArray(12).also { java.security.SecureRandom().nextBytes(it) }
        val aad = ("CastDoo-Group-v1|" + groupId).toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(groupKey, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad)
        return JSONObject()
            .put("v", 1)
            .put("nonce", Base64.encodeToString(nonce, Base64.NO_WRAP))
            .put("ciphertext", Base64.encodeToString(cipher.doFinal(plainText.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP))
    }

    fun decryptGroup(groupId: String, groupKey: ByteArray, envelope: JSONObject): String {
        val nonce = Base64.decode(envelope.getString("nonce"), Base64.NO_WRAP)
        val aad = ("CastDoo-Group-v1|" + groupId).toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(groupKey, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad)
        return String(cipher.doFinal(Base64.decode(envelope.getString("ciphertext"), Base64.NO_WRAP)), Charsets.UTF_8)
    }
}
