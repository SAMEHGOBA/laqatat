package com.laqatat.gallery

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

object VaultCrypto {
    private const val KEY_ALIAS = "laqatat_vault_key"

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    /** Writes: 1 byte IV length, IV, then GCM-encrypted content. */
    fun encryptFile(src: File, dest: File) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        FileOutputStream(dest).use { fos ->
            fos.write(iv.size)
            fos.write(iv)
            CipherOutputStream(fos, cipher).use { cos ->
                FileInputStream(src).use { it.copyTo(cos, 64 * 1024) }
            }
        }
    }

    fun decryptFile(src: File, dest: File) {
        FileInputStream(src).use { fis ->
            val ivLen = fis.read()
            if (ivLen <= 0) throw IllegalStateException("bad vault file")
            val iv = ByteArray(ivLen)
            var read = 0
            while (read < ivLen) {
                val r = fis.read(iv, read, ivLen - read)
                if (r < 0) throw IllegalStateException("bad vault file")
                read += r
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            CipherInputStream(fis, cipher).use { cis ->
                FileOutputStream(dest).use { cis.copyTo(it, 64 * 1024) }
            }
        }
    }
}
