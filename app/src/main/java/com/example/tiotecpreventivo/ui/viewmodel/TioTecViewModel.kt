package com.example.tiotecpreventivo.ui.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.tiotecpreventivo.data.AccionPreventiva
import com.example.tiotecpreventivo.data.AccionPreventivaRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

class TioTecViewModel(
    application: Application,
    private val repository: AccionPreventivaRepository
) : AndroidViewModel(application) {
    private val listaAcciones = mutableStateMapOf<Int, Boolean>()
    fun completada(id: Int) = listaAcciones[id] == true
    private var disponibles = emptySet<Int>()
    fun usarCatalogo(ids: List<Int>) {
        disponibles = ids.toSet()
    }

    private val accionesEditadas = mutableSetOf<Int>()
    private val guardadosEnCurso = mutableSetOf<Job>()

    var reiniciandoProgreso by mutableStateOf(false)
        private set
    var errorReinicio by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch {
            mostrarAccionesGuardadas(repository.obtenerTodas())
            mostrarAccionesGuardadas(repository.actualizarDesdeServidor())
        }
    }

    fun sincronizarChecklist() {
        viewModelScope.launch {
            mostrarAccionesGuardadas(repository.actualizarDesdeServidor())
        }
    }

    private fun mostrarAccionesGuardadas(acciones: List<AccionPreventiva>) {
        for (accion in acciones) {
            if (accion.id !in accionesEditadas) {
                listaAcciones[accion.id] = accion.completada
            }
        }
    }

    fun cambiarAccion(indice: Int, marcada: Boolean) {
        if (reiniciandoProgreso || indice !in disponibles) return

        accionesEditadas.add(indice)
        listaAcciones[indice] = marcada

        val guardado = viewModelScope.launch {
            repository.guardar(
                AccionPreventiva(
                    id = indice,
                    completada = marcada
                )
            )
        }
        guardadosEnCurso.add(guardado)
        guardado.invokeOnCompletion { guardadosEnCurso.remove(guardado) }
    }

    fun reiniciarProgreso() {
        val ids = disponibles.toList()
        if (reiniciandoProgreso) return

        reiniciandoProgreso = true
        errorReinicio = null
        viewModelScope.launch {
            try {
                guardadosEnCurso.toList().joinAll()
                if (repository.reiniciarProgreso(ids)) {
                    for (id in ids) {
                        listaAcciones[id] = false
                    }
                    accionesEditadas.clear()
                } else {
                    errorReinicio = "No se pudo reiniciar el progreso. Se conservaron tus marcas en este dispositivo. Intenta de nuevo."
                }
            } finally {
                reiniciandoProgreso = false
            }
        }
    }
}
