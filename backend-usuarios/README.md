# TíoTec Preventivo · Servicio de usuarios

El servicio usa JDK 17 o superior, H2 en `./data/usuarios.mv.db` y el puerto 8081.
Ejecuta los comandos desde `backend-usuarios/`. Configura `JAVA_HOME` y conserva
la misma variable de entorno `TIOTEC_JWT_SECRET` entre reinicios (al menos 32 bytes
aleatorios codificados en Base64). El servicio actualiza el esquema existente al iniciar.

Configura también `TIOTEC_INTERNAL_TOKEN` con el mismo valor que el backend preventivo.
Debe ser independiente de la clave JWT y tener al menos 32 caracteres ASCII visibles.
Consulta el [arranque conjunto y la migración pendiente](../backend/README.md).

## Validación interna

`GET /internal/v1/supervision/me/asignados` exige la credencial de servicio en
`X-TioTec-Internal-Token` y un JWT de SUPERVISOR vigente. Devuelve `supervisorId`
obtenido de la sesión y `usuarios` con solo `id` y `nombre` de las cuentas USUARIO
activas con asignación vigente. La respuesta se genera en cada consulta sin caché.


`POST /internal/v1/sesiones/validar` requiere un JWT Bearer vigente y la cabecera
`X-TioTec-Internal-Token` del servicio preventivo. La respuesta 200 incluye solo
`id`, `rol` y `activo`. La sesión inválida devuelve 401. Si la sesión es válida pero la
credencial de servicio falta o es incorrecta, devuelve 403. El cliente móvil solo usa
las rutas públicas y las rutas de usuario correspondientes a su rol.

## Correo local de prueba

Inicia un capturador SMTP local, por ejemplo Mailpit, en el puerto SMTP 1025.
Usa una terminal PowerShell nueva para que herede la configuración JWT. En esa terminal,
configura el envío local sin autenticación y ejecuta el servicio.

```powershell
$env:SPRING_MAIL_HOST = '127.0.0.1'
$env:SPRING_MAIL_PORT = '1025'
$env:TIOTEC_MAIL_FROM = 'recuperacion@example.org'
$env:TIOTEC_SMTP_AUTH = 'false'
$env:TIOTEC_SMTP_TLS = 'false'
.\mvnw.cmd spring-boot:run
```

Estas opciones de SMTP sin TLS se destinan al capturador en la propia máquina.
En Mailpit puedes leer el mensaje en `http://127.0.0.1:8025` con sus puertos predeterminados.

Para un servidor SMTP con STARTTLS, abre una nueva terminal y configura
`SPRING_MAIL_HOST`, `SPRING_MAIL_PORT` (habitualmente 587), `TIOTEC_MAIL_FROM`,
`SPRING_MAIL_USERNAME` y `SPRING_MAIL_PASSWORD` mediante el entorno local o un gestor
de secretos. Tanto `TIOTEC_SMTP_AUTH` como `TIOTEC_SMTP_TLS` valen `true` por defecto.
Mantén las credenciales fuera del repositorio y del historial de la terminal.

## Probar el flujo

1. Con una cuenta registrada, solicita el código desde otra terminal.

   ```powershell
   $auth = 'http://127.0.0.1:8081/api/v1/auth'
   $correo = Read-Host 'Correo de la cuenta'
   Invoke-RestMethod -Method Post -Uri "$auth/recuperar" -ContentType 'application/json' -Body (@{correo=$correo} | ConvertTo-Json)
   ```

2. La API devuelve HTTP 202 y el mismo mensaje para cualquier correo. La entrega se
   procesa en segundo plano. Si faltan el servidor o el remitente, el servicio registra
   un aviso general. Un 202 confirma la recepción de la solicitud, no la entrega del correo.
3. Copia el código recibido. El más reciente sustituye al anterior y vence a los 15 minutos.
   Introduce el código y la nueva contraseña sin escribirlos en el historial.

   ```powershell
   $codigo = Read-Host 'Código recibido' -AsSecureString
   $clave = Read-Host 'Nueva contraseña' -AsSecureString
   try {
       $json = @{
           token = [PSCredential]::new('codigo', $codigo).GetNetworkCredential().Password
           nuevaContrasena = [PSCredential]::new('clave', $clave).GetNetworkCredential().Password
       } | ConvertTo-Json
       Invoke-RestMethod -Method Post -Uri "$auth/restablecer" -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($json))
   } finally {
       Remove-Variable codigo, clave, json -ErrorAction SilentlyContinue
   }
   ```

4. Con HTTP 200, inicia sesión de nuevo. Los JWT anteriores de esa cuenta quedan revocados.
   HTTP 400 indica un código inválido, vencido o consumido, o una contraseña fuera de los
   límites del registro (mínimo 8 caracteres, máximo 72 bytes UTF-8).

## Verificación

`./mvnw.cmd -B verify` compila, ejecuta las pruebas y empaqueta el JAR. Las pruebas
usan H2 temporal, una clave JWT aislada y un buzón simulado en memoria.
