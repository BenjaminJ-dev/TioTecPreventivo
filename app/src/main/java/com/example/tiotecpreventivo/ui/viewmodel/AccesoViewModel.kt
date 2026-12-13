package com.example.tiotecpreventivo.ui.viewmodel

import android.app.Application
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import androidx.lifecycle.*
import com.example.tiotecpreventivo.data.*
import com.example.tiotecpreventivo.data.remote.*
import kotlinx.coroutines.*
import retrofit2.HttpException

class AccesoViewModel(app: Application) : AndroidViewModel(app) {
    private val sesiones = Sesiones.obtener(app)
    var cuenta by mutableStateOf<Cuenta?>(null)
        private set
    var ocupado by mutableStateOf(false)
        private set
    var mensaje by mutableStateOf<String?>(null)
        private set
    var reintentar by mutableStateOf(false)
        private set
    var registrado by mutableStateOf(false)
        private set

    fun cambiarFormulario() {
        registrado = false
        mensaje = null
    }

    private var activa: Sesion? = null
    private var vencimiento: Job? = null
    private val modelos = ViewModelStore()
    private var base: AppDatabase? = null
    lateinit var checklist: TioTecViewModel
        private set
    lateinit var evaluacion: EvaluacionViewModel
        private set

    init {
        viewModelScope.launch {
            sesiones.sesion.collect { s ->
                if (activa != null && s !== activa) {
                    limpiar("La sesión terminó. Inicia sesión nuevamente.")
                    if (s != null) restaurar()
                }
            }
        }
        restaurar()
    }

    fun alReanudar() {
        val s = activa ?: return
        if (sesiones.restante(s) <= 0) sesiones.cerrar(s)
    }

    fun restaurar() = ejecutar(true) { sesiones.restaurar() }

    fun entrar(correo: String, clave: String) = ejecutar {
        sesiones.iniciar(Credenciales(correo.trim().lowercase(), clave))
    }

    fun registrar(nombre: String, apellido: String, correo: String, clave: String) = ejecutar {
        sesiones.registrar(Registro(nombre.trim(), apellido.trim(), correo.trim().lowercase(), clave))
        null
    }

    private fun ejecutar(restaurando: Boolean = false, operacion: suspend () -> Sesion?) {
        if (ocupado) return
        registrado = false
        ocupado = true
        mensaje = null
        reintentar = false
        viewModelScope.launch {
            try {
                val s = withContext(Dispatchers.IO) { operacion() }
                if (s != null && s === sesiones.sesion.value) activar(s)
                else if (s == null && !restaurando) {
                    registrado = true
                    mensaje = "Cuenta creada. Inicia sesión con tu correo."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                e.response()?.errorBody()?.close()
                reintentar = restaurando && e.code() != 401
                mensaje = when (e.code()) {
                    400 -> "Revisa el nombre, el apellido, el correo y la contraseña."
                    401 -> if (restaurando) "Sesión vencida. Vuelve a entrar." else "Correo o contraseña incorrectos."
                    409 -> "Este correo ya está registrado."
                    else -> "El servidor no pudo procesar la solicitud. Reintenta."
                }
            } catch (_: Exception) {
                reintentar = restaurando
                mensaje = "No se pudo iniciar la sesión. Revisa la conexión, el permiso de red local y el servicio de usuarios."
            } finally {
                ocupado = false
            }
        }
    }

    private fun activar(s: Sesion) {
        val app = getApplication<Application>()
        val cliente = sesiones.cliente(s)
        val db = DatabaseProvider.abrir(app, s.usuario.id)
        base = db
        val repo = AccionPreventivaRepository(db.accionPreventivaDao(), {
            s.usuario.rol == "USUARIO" && (Build.VERSION.SDK_INT < 37 ||
                ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_LOCAL_NETWORK) ==
                    PackageManager.PERMISSION_GRANTED)
        }, cliente.api)
        val proveedor = ViewModelProvider(modelos, object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                modelClass.cast(when (modelClass) {
                    TioTecViewModel::class.java -> TioTecViewModel(app, repo)
                    EvaluacionViewModel::class.java -> EvaluacionViewModel(app, EvaluacionRepository(cliente.evaluacion))
                    else -> error("Modelo desconocido")
                })!!
        })
        checklist = proveedor[TioTecViewModel::class.java]
        evaluacion = proveedor[EvaluacionViewModel::class.java]
        activa = s
        cuenta = s.usuario
        vencimiento = viewModelScope.launch {
            delay(sesiones.restante(s).coerceAtLeast(1))
            withContext(Dispatchers.IO) { sesiones.cerrar(s) }
        }
    }

    fun cerrar() {
        limpiar(null)
        sesiones.cerrar()
    }

    private fun limpiar(aviso: String?) {
        activa = null
        cuenta = null
        mensaje = aviso
        reintentar = false
        vencimiento?.cancel()
        modelos.clear()
        base?.close()
        base = null
    }

    override fun onCleared() = limpiar(null)
}
