package com.example.tiotecpreventivo.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.tiotecpreventivo.ui.viewmodel.AccesoViewModel

@Composable
fun AccesoTioTec(modifier: Modifier, acceso: AccesoViewModel) {
    var registro by rememberSaveable { mutableStateOf(false) }
    var correo by rememberSaveable { mutableStateOf("") }
    var nombre by rememberSaveable { mutableStateOf("") }
    var apellido by rememberSaveable { mutableStateOf("") }
    var clave by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val ancho = Modifier.fillMaxWidth()
    val libre = !acceso.ocupado
    LaunchedEffect(acceso.registrado) {
        if (acceso.registrado) registro = false
    }
    BackHandler(registro && libre) { acceso.cambiarFormulario(); registro = false; clave = ""; error = null }
    Column(modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, androidx.compose.ui.Alignment.CenterVertically)) {
        Text("TíoTec", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
        Text(if (registro) "Crear cuenta" else "Iniciar sesión", style = MaterialTheme.typography.headlineSmall)
        if (acceso.reintentar) {
            Text(acceso.mensaje.orEmpty())
            Button(acceso::restaurar, ancho) { Text("Reintentar conexión") }
            TextButton(acceso::cerrar) { Text("Cerrar sesión guardada") }
            return@Column
        }
        if (registro) {
            OutlinedTextField(nombre, { nombre = it }, ancho, enabled = libre, singleLine = true, label = { Text("Nombre") })
            OutlinedTextField(apellido, { apellido = it }, ancho, enabled = libre, singleLine = true, label = { Text("Apellido") })
        }
        OutlinedTextField(correo, { correo = it }, ancho, enabled = libre, singleLine = true,
            label = { Text("Correo electrónico") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        OutlinedTextField(clave, { clave = it }, ancho, enabled = libre, singleLine = true,
            label = { Text("Contraseña") }, visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        if (registro) Text("Usa al menos 8 caracteres y un máximo de 72 bytes.", style = MaterialTheme.typography.bodySmall)
        (error ?: acceso.mensaje)?.let { Text(it, color = MaterialTheme.colorScheme.onSurface) }
        if (!libre) LinearProgressIndicator(ancho)
        Button(onClick = {
            val patron = Regex("""\p{L}[\p{L}\p{M} .’'-]{0,99}""")
            error = when {
                registro && !nombre.trim().matches(patron) -> "Ingresa un nombre válido de hasta 100 caracteres."
                registro && !apellido.trim().matches(patron) -> "Ingresa un apellido válido de hasta 100 caracteres."
                correo.trim().length > 254 || !correo.trim().matches(Regex("""[^@\s]+@[^@\s]+\.[^@\s]+""")) ->
                    "Ingresa un correo válido."
                clave.isBlank() -> "Ingresa tu contraseña."
                (registro && clave.codePointCount(0, clave.length) < 8) || clave.toByteArray().size > 72 ->
                    "La contraseña debe tener al menos 8 caracteres y máximo 72 bytes."
                else -> null
            }
            if (error == null) {
                if (registro) acceso.registrar(nombre, apellido, correo, clave) else acceso.entrar(correo, clave)
                clave = ""
            }
        }, modifier = ancho, enabled = libre) { Text(if (registro) "Registrarme" else "Entrar") }
        TextButton(onClick = { acceso.cambiarFormulario(); registro = !registro; error = null; clave = "" }, enabled = libre) {
            Text(if (registro) "Ya tengo cuenta" else "Crear una cuenta")
        }
    }
}
