package com.yourname.yash.util

import android.util.Base64
import java.security.*
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.SecretKeySpec

object CryptoUtils {

    /**
     * Generates an Elliptic Curve KeyPair using the secp256r1 (NIST P-256) curve.
     * ECC provides stronger security with significantly smaller keys compared to RSA.
     */
    fun generateECCKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        return kpg.generateKeyPair()
    }

    // Deprecated: Kept for migration awareness
    fun generateRSAKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        return kpg.genKeyPair()
    }

    fun keyToString(key: java.security.Key): String {
        return Base64.encodeToString(key.encoded, Base64.NO_WRAP)
    }

    fun stringToPublicKey(publicKeyString: String): PublicKey {
        val keyBytes = Base64.decode(publicKeyString, Base64.DEFAULT)
        val spec = X509EncodedKeySpec(keyBytes)
        return try {
            KeyFactory.getInstance("EC").generatePublic(spec)
        } catch (e: Exception) {
            // Fallback to RSA for legacy keys
            KeyFactory.getInstance("RSA").generatePublic(spec)
        }
    }

    fun stringToPrivateKey(privateKeyString: String): PrivateKey {
        val keyBytes = Base64.decode(privateKeyString, Base64.DEFAULT)
        val spec = PKCS8EncodedKeySpec(keyBytes)
        return try {
            KeyFactory.getInstance("EC").generatePrivate(spec)
        } catch (e: Exception) {
            // Fallback to RSA for legacy keys
            KeyFactory.getInstance("RSA").generatePrivate(spec)
        }
    }

    /**
     * ECC Hybrid Encryption (ECIES-style):
     * 1. Generate an ephemeral EC KeyPair.
     * 2. Perform ECDH agreement between Ephemeral Private and Recipient Public to derive a shared secret.
     * 3. Hash the shared secret to create a 256-bit AES key.
     * 4. Encrypt content with AES.
     * 5. Return "Base64(EphemeralPublicKey)|Base64(EncryptedContent)"
     */
    fun encryptHybrid(plainText: String, publicKey: PublicKey): String {
        if (publicKey.algorithm == "RSA") {
            return encryptRSAHybrid(plainText, publicKey)
        }
        
        return try {
            // 1. Generate Ephemeral EC KeyPair
            val ephemeralKeyPair = generateECCKeyPair()

            // 2. Derive Shared Secret (ECDH)
            val agreement = KeyAgreement.getInstance("ECDH")
            agreement.init(ephemeralKeyPair.private)
            agreement.doPhase(publicKey, true)
            val sharedSecret = agreement.generateSecret()

            // 3. Derive AES Key (using SHA-256 for key derivation)
            val md = MessageDigest.getInstance("SHA-256")
            val aesKeyBytes = md.digest(sharedSecret)
            val secretKey = SecretKeySpec(aesKeyBytes, "AES")

            // 4. Encrypt Content with AES
            val aesCipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
            aesCipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val encryptedContent = aesCipher.doFinal(plainText.toByteArray())
            val encryptedContentBase64 = Base64.encodeToString(encryptedContent, Base64.NO_WRAP)

            // 5. Ephemeral Public Key as the "Key Wrap"
            val ephemeralPublicKeyBase64 = keyToString(ephemeralKeyPair.public)

            "$ephemeralPublicKeyBase64|$encryptedContentBase64"
        } catch (e: Exception) {
            e.printStackTrace()
            ""
        }
    }

    /**
     * ECC Hybrid Decryption:
     * 1. Split "EphemeralPublicKey|EncryptedContent"
     * 2. Perform ECDH between My Private and Ephemeral Public to derive the shared secret.
     * 3. Decrypt Content with derived AES Key.
     */
    fun decryptHybrid(combinedText: String, privateKey: PrivateKey): String {
        return try {
            val parts = combinedText.split("|")
            if (parts.size != 2) {
                return decryptLegacy(combinedText, privateKey)
            }

            if (privateKey.algorithm == "RSA") {
                return decryptRSAHybrid(combinedText, privateKey)
            }

            val ephemeralPublicKeyBase64 = parts[0]
            val encryptedContentBase64 = parts[1]

            // 1. Load Ephemeral Public Key
            val ephemeralPublicKey = stringToPublicKey(ephemeralPublicKeyBase64)

            // 2. Derive Shared Secret (ECDH)
            val agreement = KeyAgreement.getInstance("ECDH")
            agreement.init(privateKey)
            agreement.doPhase(ephemeralPublicKey, true)
            val sharedSecret = agreement.generateSecret()

            // 3. Derive AES Key
            val md = MessageDigest.getInstance("SHA-256")
            val aesKeyBytes = md.digest(sharedSecret)
            val secretKey = SecretKeySpec(aesKeyBytes, "AES")

            // 4. Decrypt Content with AES
            val aesCipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
            aesCipher.init(Cipher.DECRYPT_MODE, secretKey)
            val decryptedContent = aesCipher.doFinal(Base64.decode(encryptedContentBase64, Base64.NO_WRAP))

            String(decryptedContent)
        } catch (e: Exception) {
            // If ECC logic fails, it might be a legacy RSA hybrid message
            if (privateKey.algorithm == "RSA") decryptRSAHybrid(combinedText, privateKey)
            else decryptLegacy(combinedText, privateKey)
        }
    }

    // --- Legacy RSA Support Methods ---

    private fun encryptRSAHybrid(plainText: String, publicKey: PublicKey): String {
        return try {
            val keyGen = javax.crypto.KeyGenerator.getInstance("AES")
            keyGen.init(256)
            val secretKey = keyGen.generateKey()

            val aesCipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
            aesCipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val encryptedContent = aesCipher.doFinal(plainText.toByteArray())
            val encryptedContentBase64 = Base64.encodeToString(encryptedContent, Base64.NO_WRAP)

            val rsaCipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
            rsaCipher.init(Cipher.ENCRYPT_MODE, publicKey)
            val encryptedAesKey = rsaCipher.doFinal(secretKey.encoded)
            val encryptedAesKeyBase64 = Base64.encodeToString(encryptedAesKey, Base64.NO_WRAP)

            "$encryptedAesKeyBase64|$encryptedContentBase64"
        } catch (e: Exception) { "" }
    }

    private fun decryptRSAHybrid(combinedText: String, privateKey: PrivateKey): String {
        return try {
            val parts = combinedText.split("|")
            val encryptedAesKeyBase64 = parts[0]
            val encryptedContentBase64 = parts[1]

            val rsaCipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
            rsaCipher.init(Cipher.DECRYPT_MODE, privateKey)
            val aesKeyBytes = rsaCipher.doFinal(Base64.decode(encryptedAesKeyBase64, Base64.NO_WRAP))
            val secretKey = SecretKeySpec(aesKeyBytes, "AES")

            val aesCipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
            aesCipher.init(Cipher.DECRYPT_MODE, secretKey)
            val decryptedContent = aesCipher.doFinal(Base64.decode(encryptedContentBase64, Base64.NO_WRAP))

            String(decryptedContent)
        } catch (e: Exception) { decryptLegacy(combinedText, privateKey) }
    }

    private fun decryptLegacy(encryptedText: String, privateKey: PrivateKey): String {
        return try {
            val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
            cipher.init(Cipher.DECRYPT_MODE, privateKey)
            val encryptedBytes = Base64.decode(encryptedText, Base64.DEFAULT)
            val decryptedBytes = cipher.doFinal(encryptedBytes)
            String(decryptedBytes)
        } catch (e: Exception) { "Error: Decryption Failed" }
    }

    // Main API
    fun encrypt(plainText: String, publicKey: PublicKey): String = encryptHybrid(plainText, publicKey)
    fun decrypt(encryptedText: String, privateKey: PrivateKey): String = decryptHybrid(encryptedText, privateKey)

    fun generate6DigitCode(): String {
        return (100000..999999).random().toString()
    }
}
