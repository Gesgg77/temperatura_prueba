package com.example.temperatura

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object CifradoHistorial {
    private const val ALIAS_AES = "historial_aes_v1"
    private const val ALIAS_INDICE = "historial_indice_v1"
    private const val TRANSFORMACION = "AES/GCM/NoPadding"
    private const val NONCE = 12

    private val claves = mutableMapOf<String, SecretKey>()

    @Synchronized
    private fun clave(alias: String, crear: Boolean): SecretKey {
        claves[alias]?.let { return it }
        val almacen = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (almacen.getKey(alias, null) as? SecretKey)?.let {
            claves[alias] = it
            return it
        }
        check(crear) { "Falta una clave del historial" }
        val algoritmo = if (alias == ALIAS_AES) KeyProperties.KEY_ALGORITHM_AES
            else KeyProperties.KEY_ALGORITHM_HMAC_SHA256
        val permisos = if (alias == ALIAS_AES) KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            else KeyProperties.PURPOSE_SIGN
        val configuracion = KeyGenParameterSpec.Builder(alias, permisos).setKeySize(256)
        if (alias == ALIAS_AES) configuracion.setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        return KeyGenerator.getInstance(algoritmo, "AndroidKeyStore").run {
            init(configuracion.build())
            generateKey()
        }.also { claves[alias] = it }
    }

    fun prepararClaves() {
        clave(ALIAS_AES, crear = true)
        clave(ALIAS_INDICE, crear = true)
    }

    fun indice(id: String): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(clave(ALIAS_INDICE, crear = false))
        doFinal(id.toByteArray(Charsets.UTF_8))
    }

    fun cifrar(datos: String, contexto: String): ByteArray = Cipher.getInstance(TRANSFORMACION).run {
        init(Cipher.ENCRYPT_MODE, clave(ALIAS_AES, crear = false))
        updateAAD(contexto.toByteArray(Charsets.US_ASCII))
        check(iv.size == NONCE)
        iv + doFinal(datos.toByteArray(Charsets.UTF_8))
    }

    fun descifrar(datos: ByteArray, contexto: String): String = Cipher.getInstance(TRANSFORMACION).run {
        require(datos.size >= NONCE + 16)
        init(Cipher.DECRYPT_MODE, clave(ALIAS_AES, crear = false), GCMParameterSpec(128, datos, 0, NONCE))
        updateAAD(contexto.toByteArray(Charsets.US_ASCII))
        doFinal(datos, NONCE, datos.size - NONCE).toString(Charsets.UTF_8)
    }
}
