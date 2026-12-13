package com.example.tiotecpreventivo.ui.viewmodel

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.example.tiotecpreventivo.data.AccionPreventiva
import com.example.tiotecpreventivo.data.AccionPreventivaRepository
import com.example.tiotecpreventivo.data.AccionPreventivaRepositoryTest.ApiFake
import com.example.tiotecpreventivo.data.AccionPreventivaRepositoryTest.DaoEnMemoria
import com.example.tiotecpreventivo.data.remote.AccionChecklistRemota
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
@OptIn(ExperimentalCoroutinesApi::class)
class TioTecViewModelTest {
    private val viewModelStore = ViewModelStore()
    private val dispatcher = StandardTestDispatcher()
    private val dao = DaoEnMemoria()
    private val api = ApiFake()
    private lateinit var modelo: TioTecViewModel

    @Before
    fun prepararModelo() {
        Dispatchers.setMain(dispatcher)
        val factory = object : ViewModelProvider.Factory {
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T =
                modelClass.cast(TioTecViewModel(RuntimeEnvironment.getApplication(),
                    AccionPreventivaRepository(dao, { true }, api)))!!
        }
        modelo = ViewModelProvider(viewModelStore, factory)[TioTecViewModel::class.java]
        modelo.usarCatalogo((0..3).toList())
    }

    @After
    fun limpiarModelo() {
        viewModelStore.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun cambiarCasillaGuardaSuIndiceYAmbosValores() = runBlocking {
        dispatcher.scheduler.runCurrent()

        modelo.cambiarAccion(2, true)
        dispatcher.scheduler.runCurrent()
        assertEquals(listOf(false, false, true, false), (0..3).map(modelo::completada))
        assertEquals(AccionPreventiva(2, true, false), dao.obtener(2))

        modelo.cambiarAccion(2, false)
        dispatcher.scheduler.runCurrent()
        assertEquals(listOf(false, false, false, false), (0..3).map(modelo::completada))
        assertEquals(AccionPreventiva(2, false, false), dao.obtener(2))
        assertEquals(listOf("GET", "PUT 2 true", "PUT 2 false"), api.llamadas)
    }

    @Test
    fun cargarChecklistCombinaServidorYRoomSinPisarUnaMarcaPendiente() = runBlocking {
        val pendiente = AccionPreventiva(0, true)
        dao.guardar(pendiente)
        api.accionesRemotas = listOf(
            AccionChecklistRemota(0, false),
            AccionChecklistRemota(1, true),
            AccionChecklistRemota(7, true)
        )
        api.alActualizar = { throw IOException("Sin conexión") }

        dispatcher.scheduler.runCurrent()

        assertEquals(listOf(true, true, false, false), (0..3).map(modelo::completada))
        assertEquals(pendiente, dao.obtener(0))
        assertEquals(listOf("GET", "PUT 0 true"), api.llamadas)
    }

    @Test
    fun sincronizarConUnaEdicionEnColaConservaLaMarcaDePantalla() {
        dispatcher.scheduler.runCurrent()
        api.accionesRemotas = listOf(AccionChecklistRemota(2, false))

        modelo.sincronizarChecklist()
        modelo.cambiarAccion(2, true)
        dispatcher.scheduler.runCurrent()

        assertTrue((0..3).map(modelo::completada)[2])
        assertEquals(listOf("GET", "GET", "PUT 2 true"), api.llamadas)
    }

    @Test
    fun reinicioExitosoEsperaTodasLasEliminacionesEIgnoraIntentosRepetidos() = runBlocking {
        dao.guardar(AccionPreventiva(1, true, false))
        dispatcher.scheduler.runCurrent()
        val ultimaEliminacion = CompletableDeferred<Unit>()
        api.alEliminar = { id ->
            if (id == 3) ultimaEliminacion.await()
            Response.success(204, Unit)
        }

        modelo.reiniciarProgreso()
        dispatcher.scheduler.runCurrent()
        assertTrue(modelo.reiniciandoProgreso)
        assertTrue((0..3).map(modelo::completada)[1])
        assertNotNull(dao.obtener(1))

        modelo.reiniciarProgreso()
        modelo.cambiarAccion(0, true)
        assertFalse((0..3).map(modelo::completada)[0])
        ultimaEliminacion.complete(Unit)
        dispatcher.scheduler.runCurrent()

        assertEquals(listOf("GET", "DELETE 0", "DELETE 1", "DELETE 2", "DELETE 3"), api.llamadas)
        assertEquals(listOf(false, false, false, false), (0..3).map(modelo::completada))
        assertTrue(dao.obtenerTodas().isEmpty())
        assertFalse(modelo.reiniciandoProgreso)
        assertNull(modelo.errorReinicio)
    }

    @Test
    fun reinicioFallidoConservaLasMarcasYExponeElError() = runBlocking {
        val guardada = AccionPreventiva(1, true, false)
        dao.guardar(guardada)
        dispatcher.scheduler.runCurrent()
        api.alEliminar = { id ->
            if (id == 1) throw IOException("Sin conexión")
            Response.success(204, Unit)
        }

        modelo.reiniciarProgreso()
        dispatcher.scheduler.runCurrent()

        assertEquals(listOf("GET", "DELETE 0", "DELETE 1"), api.llamadas)
        assertEquals(listOf(false, true, false, false), (0..3).map(modelo::completada))
        assertEquals(listOf(guardada), dao.obtenerTodas())
        assertFalse(modelo.reiniciandoProgreso)
        assertNotNull(modelo.errorReinicio)
    }

    @Test
    fun soloUsaIdsDelCatalogoActual() = runBlocking {
        dispatcher.scheduler.runCurrent()
        modelo.usarCatalogo(listOf(15))
        modelo.cambiarAccion(0, true)
        modelo.cambiarAccion(15, true)
        dispatcher.scheduler.runCurrent()
        assertTrue(modelo.completada(15))
        assertNull(dao.obtener(0))
    }

    @Test
    fun indicesInvalidosNoGuardanAcciones() = runBlocking {
        dispatcher.scheduler.runCurrent()

        for (indice in listOf(-1, 4)) {
            modelo.cambiarAccion(indice, true)
        }
        dispatcher.scheduler.runCurrent()

        assertEquals(listOf(false, false, false, false), (0..3).map(modelo::completada))
        assertTrue(dao.obtenerTodas().isEmpty())
        assertEquals(listOf("GET"), api.llamadas)
    }

}
