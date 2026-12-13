package com.example.tiotecpreventivo.data

import com.example.tiotecpreventivo.data.remote.CambioRespuesta
import com.example.tiotecpreventivo.data.remote.Consejo
import com.example.tiotecpreventivo.data.remote.EvaluacionApiService
import java.io.IOException

data class PreguntaEvaluacion(
    val id: Int,
    val texto: String,
    val respuesta: Boolean?,
    val recomendacion: Consejo?
)

class EvaluacionRepository(private val api: EvaluacionApiService) {
    suspend fun cargar(): List<PreguntaEvaluacion> {
        val evaluacion = api.evaluacion()
        val preguntas = api.preguntas()
        if (preguntas.isEmpty()) throw IOException("No hay preguntas activas.")
        val respuestas = evaluacion.respuestas.associate { it.preguntaId to it.respuesta }
        return preguntas.sortedBy { it.orden }.map {
            PreguntaEvaluacion(it.id, it.texto, respuestas[it.id], it.recomendacion)
        }
    }

    suspend fun guardar(id: Int, respuesta: Boolean) =
        api.guardar(id, CambioRespuesta(respuesta))
}
