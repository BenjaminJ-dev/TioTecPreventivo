# TíoTec Preventivo

Aplicación Android desarrollada para promover hábitos de seguridad digital mediante una evaluación preventiva y recomendaciones prácticas.

## Integrantes 

- BenjaminJ-dev
- Matías Bustos

## Funcionalidades

- Evaluación de hábitos de seguridad digital con preguntas de respuesta Sí/No.
- Validación de respuestas antes de mostrar el resultado, con avisos visuales para preguntas sin contestar.
- Recomendaciones preventivas según las respuestas de la evaluación.
- Lista de acciones preventivas que se pueden marcar como completadas.
- Persistencia local del estado de las acciones mediante Room.
- Recordatorio mediante notificación.
- Captura y vista previa de una foto usando la cámara del dispositivo.
- Navegación entre las pantallas de inicio, evaluación y resultados con transiciones animadas.

## Tecnologías utilizadas

- Kotlin
- Jetpack Compose y Material 3
- ViewModel
- Room
- Coroutines
- Activity Result API para permisos, notificaciones y cámara

## Requisitos

- Windows con PowerShell
- Android Studio (su JDK integrado sirve para los backends)
- Emulador con Android 7.0 (API 24) o posterior
- Conexión a internet la primera vez
- Puertos 8080 y 8081 libres

## Cómo ejecutar el proyecto

1. Descarga el repositorio y descomprímelo.
2. Abre la carpeta en Android Studio y espera la sincronización de Gradle.
3. Selecciona un emulador y la configuración **app**.
4. Pulsa **Run**. Los backends se compilan y arrancan solos; la primera vez puede tardar varios minutos.
5. Regístrate en la app. Las bases de datos parten vacías.

## Backends locales

Desde la terminal, en la carpeta del proyecto:

- Ver estado: `.\tiotec.cmd estado`
- Iniciar: `.\tiotec.cmd iniciar`
- Detener: `.\tiotec.cmd detener`

Los backends quedan encendidos al cerrar la app. Para recompilarlos tras cambiar código Java, deténlos y ejecuta `.\mvnw.cmd -B verify` en la carpeta correspondiente.

La recuperación de contraseña por correo requiere configurar un servidor SMTP aparte.

## Base de datos

Los datos persisten en archivos H2 aunque se reinicien los backends o el equipo:

- Usuarios: `backend-usuarios/data/usuarios.mv.db`
- Preventivo: `backend/data/tiotec.mv.db`

Se pierden si se borran las carpetas `data` o se usa otra copia del proyecto.

### Acceder a H2

Con los backends compilados al menos una vez, desde PowerShell en la carpeta del proyecto:

```powershell
.\tiotec.cmd detener
$h2 = (Get-ChildItem "$HOME\.m2\repository\com\h2database\h2" -Recurse -Filter "h2-*.jar" | Select-Object -Last 1).FullName
& "$env:ProgramFiles\Android\Android Studio\jbr\bin\java.exe" -cp $h2 org.h2.tools.Console
```

La terminal queda ocupada mientras la consola esté abierta. Si el navegador no se abre solo, entra a `http://localhost:8082` (sin `/h2-console`). Si se abre con una IP de red, cambia la IP por `localhost`.

En el login, borra la URL JDBC que viene por defecto y reemplaza `RUTA` por la carpeta del proyecto, usando `/`:

| Base | JDBC URL | Usuario | Contraseña |
|---|---|---|---|
| Usuarios | `jdbc:h2:file:RUTA/backend-usuarios/data/usuarios;IFEXISTS=TRUE` | (vacío) | (vacía) |
| Preventivo | `jdbc:h2:file:RUTA/backend/data/tiotec;IFEXISTS=TRUE` | `sa` | (vacía) |

Si la base de usuarios no conecta con el usuario vacío, prueba con `sa`.

- Los backends deben estar detenidos, porque bloquean los archivos.
- Al terminar, pulsa desconectar y cierra la consola con `Ctrl + C` **antes** de ejecutar la app. Si sigue conectada, mantiene el archivo bloqueado y los backends no arrancan.
- Al apagar el equipo no queda nada corriendo y los datos se conservan. Al volver a encenderlo, ejecuta la app con Run y, para entrar a H2, repite los comandos de arriba.
- No borres los archivos de las carpetas `data` para liberar un bloqueo.

La base Room de la app se revisa aparte en Android Studio: **App Inspection → Database Inspector**, con la app abierta.

## Estructura principal

- `app/src/main/java/com/example/tiotecpreventivo/ui/screens`: pantallas de inicio, evaluación y resultados.
- `app/src/main/java/com/example/tiotecpreventivo/ui/viewmodel`: estado y lógica de la interfaz.
- `app/src/main/java/com/example/tiotecpreventivo/data`: base de datos Room, DAO, entidades y repositorio.
