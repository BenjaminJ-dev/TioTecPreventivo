package com.example.tiotecpreventivo.data.remote

import android.content.Context
import com.example.tiotecpreventivo.R
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import org.xmlpull.v1.XmlPullParser
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

class Servidores(val usuarios: String, val preventivo: String) {
    companion object {
        fun local(contexto: Context): Servidores {
            // Una sola dirección para Retrofit y la excepción HTTP de Android.
            val host = contexto.resources.getXml(R.xml.checklist_network_security).use { xml ->
                while (xml.next() != XmlPullParser.END_DOCUMENT) {
                    if (xml.eventType == XmlPullParser.START_TAG && xml.name == "domain") {
                        return@use xml.nextText().trim()
                    }
                }
                error("Falta el dominio de TíoTec")
            }
            return Servidores(
                contexto.getString(R.string.url_usuarios, host),
                contexto.getString(R.string.url_preventivo, host)
            )
        }
    }
}

private val transporte = OkHttpClient.Builder()
    .callTimeout(10, TimeUnit.SECONDS)
    .followRedirects(false)
    .followSslRedirects(false)
    .build()

private fun retrofit(url: String, cliente: OkHttpClient) = Retrofit.Builder()
    .baseUrl(url)
    .client(cliente)
    .addConverterFactory(GsonConverterFactory.create())
    .build()

fun accesoPublico(url: String): AccesoApi =
    retrofit(url, transporte).create(AccesoApi::class.java)

// Cada cliente queda ligado a la sesión que inició la operación, incluso si cambia la cuenta.
class ChecklistRetrofit(
    servidores: Servidores,
    sesion: Sesion,
    vigente: () -> Boolean,
    invalidar: () -> Unit
) {
    private val cliente = transporte.newBuilder().addInterceptor { cadena ->
        if (!vigente()) throw IOException("Sesión cerrada")
        val peticion = cadena.request().newBuilder()
            .header("Authorization", "Bearer " + sesion.token).build()
        val respuesta = cadena.proceed(peticion)
        if (respuesta.code == 401) invalidar()
        respuesta
    }.build()
    private val preventivo = retrofit(servidores.preventivo, cliente)
    val api = preventivo.create(ChecklistApiService::class.java)
    val evaluacion = preventivo.create(EvaluacionApiService::class.java)
    val usuarios = retrofit(servidores.usuarios, cliente).create(PerfilApi::class.java)
}
