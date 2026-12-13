package com.example.tiotecpreventivo.data

import android.content.Context
import android.util.Base64
import androidx.core.app.NotificationManagerCompat
import com.example.tiotecpreventivo.RecordatorioPreventivoWorker
import com.example.tiotecpreventivo.data.remote.*
import com.google.gson.JsonParser
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class Sesiones(
    private val servidores: Servidores,
    private val archivo: PersistenciaSesion,
    private val alCerrar: () -> Unit = {}
) {
    private val acceso = accesoPublico(servidores.usuarios)
    private val actual = MutableStateFlow<Sesion?>(null)
    val sesion = actual.asStateFlow()

    suspend fun registrar(datos: Registro) = acceso.registrar(datos)

    suspend fun iniciar(datos: Credenciales): Sesion {
        val nueva = acceso.iniciar(datos)
        if (restante(nueva) <= 0) throw IOException("Sesión vencida")
        guardar(nueva)
        return nueva
    }

    // La expiración local solo permite descartar sesiones. El servidor valida firma y estado.
    fun restante(s: Sesion): Long = runCatching {
        val payload = Base64.decode(s.token.split('.')[1], Base64.URL_SAFE or Base64.NO_WRAP)
        JsonParser.parseString(String(payload, Charsets.UTF_8)).asJsonObject["exp"].asLong * 1000L -
            System.currentTimeMillis()
    }.getOrDefault(0L)

    @Synchronized
    private fun guardar(s: Sesion) {
        UUID.fromString(s.usuario.id)
        archivo.guardar(s)
        actual.value = s
    }

    @Synchronized
    private fun recuperar(): Sesion? {
        actual.value?.let { return it }
        val leida = try { archivo.leer() } catch (_: Exception) {
            archivo.borrar()
            null
        } ?: return null
        actual.value = leida
        return leida
    }

    suspend fun restaurar(): Sesion? {
        val previa = recuperar() ?: return null
        if (!vigente(previa)) return null
        val cuenta = cliente(previa).usuarios.consultar()
        return synchronized(this) {
            if (actual.value !== previa) return@synchronized actual.value
            if (cuenta.id != previa.usuario.id) {
                cerrar(previa)
                return@synchronized null
            }
            if (cuenta.rol != previa.usuario.rol || cuenta.nombre != previa.usuario.nombre ||
                cuenta.correo != previa.usuario.correo) guardar(Sesion(previa.token, cuenta))
            actual.value
        }
    }

    fun cliente(s: Sesion) = ChecklistRetrofit(servidores, s, { vigente(s) }, { cerrar(s) })

    private fun vigente(s: Sesion): Boolean {
        if (actual.value !== s) return false
        if (restante(s) > 0) return true
        cerrar(s)
        return false
    }

    @Synchronized
    fun cerrar(s: Sesion? = actual.value) {
        if (actual.value !== s) return
        archivo.borrar()
        actual.value = null
        alCerrar()
    }

    companion object {
        private var instancia: Sesiones? = null

        @Synchronized
        fun obtener(contexto: Context): Sesiones {
            instancia?.let { return it }
            val app = contexto.applicationContext
            val urls = Servidores.local(app)
            return Sesiones(urls, ArchivoSesion(app, urls.usuarios + urls.preventivo)) {
                RecordatorioPreventivoWorker.cancelar(app)
                NotificationManagerCompat.from(app).cancel(1)
            }.also { instancia = it }
        }
    }
}
