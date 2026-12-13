package com.example.tiotecpreventivo.data.remote

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST

class Credenciales(val correo: String, val contrasena: String)
class Registro(val nombre: String, val apellido: String, val correo: String, val contrasena: String)
class Cuenta(val id: String, val nombre: String, val correo: String, val rol: String)
class Sesion(val token: String, val usuario: Cuenta)

interface AccesoApi {
    @POST("api/v1/auth/registro")
    suspend fun registrar(@Body datos: Registro): Cuenta

    @POST("api/v1/auth/login")
    suspend fun iniciar(@Body datos: Credenciales): Sesion
}

interface PerfilApi {
    @GET("api/v1/usuarios/me")
    suspend fun consultar(): Cuenta
}
