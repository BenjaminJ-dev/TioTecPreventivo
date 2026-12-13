package com.example.tiotecpreventivo.data

import com.example.tiotecpreventivo.data.remote.*
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.HttpException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class SesionesTest {
    private val id = UUID.randomUUID().toString()
    private val perfil = """{"id":"$id","nombre":"Ana","correo":"ana@example.org","rol":"USUARIO"}"""
    private val clave = UUID.randomUUID().toString()
    private val credenciales = Credenciales("ana@example.org", clave)
    private val token = jwt(System.currentTimeMillis() / 1000 + 600)
    private val solicitudes = ConcurrentLinkedQueue<String>()
    private lateinit var urls: Servidores
    private lateinit var sesiones: Sesiones
    private val usuarios = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val preventivo = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    @Volatile private var estado = 200
    private val archivo = object : PersistenciaSesion {
        var datos: Sesion? = null
        override fun guardar(sesion: Sesion) { datos = sesion }
        override fun leer() = datos
        override fun borrar() { datos = null }
    }

    private fun jwt(exp: Long): String {
        val carga = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"exp":$exp}""".toByteArray())
        return "prueba.$carga.firma"
    }

    @Before
    fun preparar() {
        for (servidor in listOf(usuarios, preventivo)) {
            servidor.createContext("/api/v1/") { llamada ->
                llamada.use {
                    val ruta = it.requestURI.path.removePrefix("/api/v1/")
                    val publico = ruta.startsWith("auth/")
                    val cabecera = it.requestHeaders.getFirst("Authorization")
                    val autorizado = if (publico) cabecera == null else cabecera == "Bearer $token"
                    val campos = if (publico) JsonParser.parseString(it.requestBody.bufferedReader().readText())
                        .asJsonObject.keySet().sorted().joinToString() else ""
                    val servicio = if (servidor === usuarios) "usuarios" else "preventivo"
                    solicitudes.add("$servicio ${it.requestMethod} $ruta $autorizado $campos".trim())
                    val cuerpo = when (ruta) {
                        "auth/login" -> """{"token":"$token","usuario":$perfil}"""
                        "auth/registro", "usuarios/me" -> perfil.dropLast(1) + ""","apellido":"Díaz"}"""
                        else -> "[]"
                    }.toByteArray()
                    val codigo = if (ruta == "auth/registro" && estado == 200) 201 else estado
                    it.sendResponseHeaders(codigo, cuerpo.size.toLong())
                    it.responseBody.write(cuerpo)
                }
            }
            servidor.start()
        }
        urls = Servidores("http://127.0.0.1:${usuarios.address.port}/", "http://127.0.0.1:${preventivo.address.port}/")
        sesiones = Sesiones(urls, archivo)
    }

    @After
    fun detener() {
        usuarios.stop(0)
        preventivo.stop(0)
    }

    @Test
    fun registroSinRolNiSesionAutomatica() = runBlocking {
        val usuario = sesiones.registrar(Registro("Ana", "Díaz", credenciales.correo, clave))
        assertEquals("USUARIO", usuario.rol)
        assertNull(archivo.datos)
        assertEquals("usuarios POST auth/registro true apellido, contrasena, correo, nombre", solicitudes.single())
    }

    @Test
    fun loginRestauraConPerfilYEnviaBearerEnAmbosServicios() = runBlocking {
        sesiones.iniciar(credenciales)
        assertEquals(id, archivo.datos!!.usuario.id)
        val reinicio = Sesiones(urls, archivo)
        val sesion = reinicio.restaurar()!!
        assertEquals("USUARIO", sesion.usuario.rol)
        val cliente = reinicio.cliente(sesion)
        cliente.api.obtenerTodas()
        cliente.evaluacion.preguntas()
        assertEquals(listOf("usuarios POST auth/login true contrasena, correo",
            "usuarios GET usuarios/me true", "preventivo GET acciones-preventivas/me true",
            "preventivo GET preguntas true"), solicitudes.toList())
    }

    @Test
    fun cerrarBorraSesionYBloqueaElClienteAnterior() = runBlocking {
        sesiones.iniciar(credenciales)
        val anterior = sesiones.cliente(sesiones.sesion.value!!)
        sesiones.cerrar()
        assertNull(sesiones.sesion.value)
        assertNull(Sesiones(urls, archivo).restaurar())
        sesiones.iniciar(credenciales)
        assertTrue(runCatching { anterior.api.obtenerTodas() }.isFailure)
        assertEquals(2, solicitudes.size)
    }

    @Test
    fun erroresDeAccesoNoCreanSesion() = runBlocking {
        estado = 409
        val duplicado = runCatching {
            sesiones.registrar(Registro("Ana", "Díaz", credenciales.correo, clave))
        }.exceptionOrNull()
        assertEquals(409, (duplicado as HttpException).code())
        estado = 401
        val rechazo = runCatching { sesiones.iniciar(credenciales) }.exceptionOrNull()
        assertEquals(401, (rechazo as HttpException).code())
        assertNull(archivo.datos)
        assertNull(sesiones.sesion.value)
    }

    @Test
    fun falloTemporalPermiteReintentarSinBorrarElToken() = runBlocking {
        sesiones.iniciar(credenciales)
        val reinicio = Sesiones(urls, archivo)
        estado = 503
        val fallo = runCatching { reinicio.restaurar() }.exceptionOrNull()
        assertEquals(503, (fallo as HttpException).code())
        assertNotNull(archivo.datos)
        estado = 200
        assertEquals(id, reinicio.restaurar()?.usuario?.id)
    }

    @Test
    fun tokenVencidoNoSeEnvia() = runBlocking {
        archivo.datos = Sesion(jwt(1), Cuenta(id, "Ana", credenciales.correo, "USUARIO"))
        assertNull(sesiones.restaurar())
        assertNull(archivo.datos)
        assertTrue(solicitudes.isEmpty())
    }

    @Test
    fun revocacionEnCualquieraDeLosServiciosEliminaSesion() = runBlocking {
        sesiones.iniciar(credenciales)
        estado = 401
        val resultado = sesiones.cliente(sesiones.sesion.value!!).api.obtenerTodas()
        assertEquals(401, resultado.code())
        resultado.errorBody()?.close()
        assertNull(archivo.datos)
        estado = 200
        sesiones.iniciar(credenciales)
        estado = 401
        val error = runCatching { Sesiones(urls, archivo).restaurar() }.exceptionOrNull()
        assertEquals(401, (error as HttpException).code())
        assertNull(archivo.datos)
    }
}
