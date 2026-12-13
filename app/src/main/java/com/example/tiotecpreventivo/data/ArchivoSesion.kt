package com.example.tiotecpreventivo.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.example.tiotecpreventivo.data.remote.Sesion
import com.google.gson.Gson
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface PersistenciaSesion {
    fun leer(): Sesion?
    fun guardar(sesion: Sesion)
    fun borrar()
}

class ArchivoSesion(contexto: Context, servidor: String) : PersistenciaSesion {
    private val archivo = AtomicFile(File(contexto.noBackupFilesDir, "sesion.bin"))
    private val gson = Gson()
    private val origen = servidor.toByteArray()
    private val alias = "TioTecSesion"
    private fun clave(): SecretKey {
        val almacen = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (almacen.getKey(alias, null) as? SecretKey)?.let { return it }
        val generador = KeyGenerator.getInstance("AES", "AndroidKeyStore")
        generador.init(KeyGenParameterSpec.Builder(alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return generador.generateKey()
    }

    override fun leer(): Sesion? {
        if (!archivo.baseFile.exists()) return null
        val datos = archivo.readFully()
        val cifrado = Cipher.getInstance("AES/GCM/NoPadding")
        cifrado.init(Cipher.DECRYPT_MODE, clave(), GCMParameterSpec(128, datos, 0, 12))
        cifrado.updateAAD(origen)
        return gson.fromJson(String(cifrado.doFinal(datos, 12, datos.size - 12), Charsets.UTF_8), Sesion::class.java)
    }

    override fun guardar(sesion: Sesion) {
        val cifrado = Cipher.getInstance("AES/GCM/NoPadding")
        cifrado.init(Cipher.ENCRYPT_MODE, clave())
        cifrado.updateAAD(origen)
        val bytes = cifrado.iv + cifrado.doFinal(gson.toJson(sesion).toByteArray())
        val salida = archivo.startWrite()
        try {
            salida.write(bytes)
            archivo.finishWrite(salida)
        } catch (error: Exception) {
            archivo.failWrite(salida)
            throw error
        }
    }

    override fun borrar() = archivo.delete()
}
