# TíoTec · Servicio preventivo

El servicio preventivo usa `127.0.0.1:8080` y su propia H2 en `backend/data/tiotec.mv.db`.
El servicio de usuarios usa `127.0.0.1:8081` y `backend-usuarios/data/usuarios.mv.db`.
Cada uno se compila desde su carpeta con JDK 17 o superior y `.\mvnw.cmd -B verify`.

## Arranque local en Windows

En PowerShell, desde la raíz del repositorio (la carpeta que contiene `gradlew.bat`),
ejecuta estos comandos por separado según lo que necesites.

```powershell
.\tiotec.cmd estado
.\tiotec.cmd iniciar
.\tiotec.cmd detener
```

- **estado** muestra PID y respuesta HTTP. En 8081 se esperan cuatro roles y HTTP 200.
  En 8080 se prueba un JWT inválido y se espera HTTP 401. Esta prueba confirma el rechazo,
  pero no reemplaza una consulta con una cuenta real.
- **iniciar** ejecuta los JAR en segundo plano desde sus propias carpetas, primero
  usuarios y luego preventivo. Si alguno de los puertos está ocupado, no inicia copias.
  Puedes cerrar la terminal después de comprobar el resultado.
- **detener** envía Ctrl+C primero al preventivo y luego a usuarios. Solo acepta
  procesos del iniciador con la ruta de este proyecto y una consola exclusiva.
  Si ejecutaste Maven manualmente, pulsa Ctrl+C en la terminal donde aparece
  `Started UsuariosApplication` o `Started TioTecBackendApplication` y espera el cierre.
  Revisa `estado` antes de reintentar. No borres archivos H2 para liberar bloqueos.

El iniciador usa Windows PowerShell con RemoteSigned solo para ese proceso.
Requiere un JDK 17 o superior en `JAVA_HOME` o un Microsoft JDK 17 instalado en
`$HOME\.jdks`. Usa la variable de entorno estable `TIOTEC_JWT_SECRET` de usuarios
(32 bytes aleatorios como mínimo codificados en Base64). Si la configuraste en Windows,
abre una terminal nueva. No imprimas ni guardes la clave en el repositorio.

`Servicios-TioTec.ps1` genera 48 bytes aleatorios en memoria en cada arranque y
comparte el mismo `TIOTEC_INTERNAL_TOKEN` con ambas JVM por entorno. No necesita
un archivo de secretos. Mantén el puerto de usuarios predeterminado 8081.
El administrador inicial y el [correo de recuperación](../backend-usuarios/README.md)
son opcionales para el arranque. No inicies otra copia desde Android Studio.

Si faltan los JAR o cambiaste código Java, detén los servicios y recompila desde
la raíz antes de iniciar. Los wrappers requieren `JAVA_HOME` o Java en el PATH.

```powershell
Push-Location .\backend-usuarios
.\mvnw.cmd -B verify
Pop-Location
Push-Location .\backend
.\mvnw.cmd -B verify
Pop-Location
```

Comprueba que ambos indiquen `BUILD SUCCESS` y ejecuta `.\tiotec.cmd iniciar`.

Los servicios se comunican por HTTP exclusivamente en la interfaz de bucle local, sin proxy
ni redirecciones. Este diseño supone un único equipo de confianza. Para separar los equipos
se necesita un transporte autenticado y cifrado. Evita el registro de cabeceras HTTP.

## Validación de sesión

El cliente envía únicamente `Authorization: Bearer <JWT>` al preventivo.
Por cada solicitud con Bearer, el preventivo consulta `POST /internal/v1/sesiones/validar`
en usuarios y añade su propia cabecera `X-TioTec-Internal-Token`. El destino es fijo en
`127.0.0.1` y el puerto se puede ajustar con `TIOTEC_USUARIOS_PUERTO` (8081 por defecto).
Usuarios valida firma HS256, emisor, caducidad, cuenta activa y versión de sesión.
La respuesta interna contiene únicamente `id`, `rol` vigente en H2 y `activo`.
Cada solicitud requiere una validación nueva.

- `GET /api/v1/preguntas` permite a USUARIO y ESPECIALISTA leer el catálogo activo.
- HTTP 401 indica ausencia de JWT o sesión inválida, vencida, revocada o inactiva.
- HTTP 403 indica que la sesión carece de permiso o que la ruta está bloqueada.
- HTTP 503 indica fallo de validación remota, incluidos tiempo agotado, respuesta inesperada
  o rechazo de la credencial interna. La operación queda denegada.

Android envía el JWT de la sesión a ambos servicios desde el emulador. La consola web H2 está desactivada.

## Evaluación y checklist por cuenta

Todas las rutas siguientes requieren el rol USUARIO y un JWT vigente. El propietario
proviene del principal que Spring Security crea con la respuesta de `ValidadorSesion`.
El cliente solo envía el identificador del elemento y su estado. El prefijo es `/api/v1`.

| Método | Ruta | Cuerpo o resultado |
| --- | --- | --- |
| GET | `/evaluaciones/me` | `usuarioId`, `respuestas` y `preguntasPendientes`. |
| PUT | `/evaluaciones/me/respuestas/{preguntaId}` | `{"respuesta":true}` crea o actualiza la respuesta. |
| GET | `/acciones-preventivas/me` | Lista de marcas propias, ordenadas por ID. |
| POST | `/acciones-preventivas/me` | `{"id":0,"completada":false}` devuelve 201 y la ubicación. |
| GET | `/acciones-preventivas/me/{id}` | Marca propia para la acción indicada. |
| PUT | `/acciones-preventivas/me/{id}` | `{"completada":true}` actualiza la marca. |
| DELETE | `/acciones-preventivas/me/{id}` | Elimina la marca propia y devuelve 204. |

Los IDs iniciales son 1 a 4 para preguntas y 0 a 3 para recomendaciones. Las nuevas versiones reciben IDs independientes.
Una pregunta inexistente o una marca ausente en la cuenta devuelve 404. Un alta
duplicada en la misma cuenta devuelve 409. Enviar campos de identidad en el cuerpo
devuelve 400. Los parámetros de consulta no seleccionan cuentas.

Al iniciar el servicio, H2 crea de forma idempotente `respuestas_usuario` con clave
`(usuario_id, pregunta_id)` y `acciones_usuario` con clave `(usuario_id, id)`.
Las tablas `respuestas_evaluacion` y `acciones_preventivas` se conservan como legado
sin propietario verificado. Ninguna fila se copia automáticamente, incluso si un
UUID anterior coincide con el de una cuenta.

## Catálogo versionado

`GET /api/v1/preguntas` devuelve las preguntas activas en orden. Cada una incluye
`id`, `texto`, `orden` y `recomendacion` con su propio `id` y `texto`, o null si no hay
una recomendación activa. El checklist usa el ID de la recomendación. Android
todavía requiere adaptar su catálogo fijo para consumir las nuevas versiones.

Solo ESPECIALISTA puede escribir. Todas las rutas llevan el prefijo `/api/v1`.

| Método | Ruta | Cuerpo |
| --- | --- | --- |
| POST | `/preguntas` | `{"texto":"¿Tienes una copia reciente?"}` |
| POST | `/recomendaciones` | `{"preguntaId":5,"texto":"Programa copias semanales."}` |
| PUT | `/preguntas/{id}` o `/recomendaciones/{id}` | `{"texto":"Texto revisado"}` |
| DELETE | `/preguntas/{id}` o `/recomendaciones/{id}` | Sin cuerpo. Desactivación lógica. |

El alta devuelve 201, la edición 200 y la desactivación 204. Texto obligatorio
de 1 a 512 caracteres. Campos adicionales o inválidos devuelven 400, versiones
inexistentes o inactivas 404 y una segunda recomendación activa para la misma
pregunta 409. Para cambiar la asociación hay que desactivar y crear otra.

Cuando cambia el texto, el PUT devuelve la versión nueva con ID propio.
La versión anterior conserva texto, respuestas y marcas en H2. Al editar una
pregunta se mantiene su posición, se copia su recomendación activa con un ID
nuevo y se requiere una respuesta nueva. Al desactivar una pregunta también
se desactiva su recomendación. El progreso actual solo considera versiones activas.
El arranque inserta únicamente las filas iniciales ausentes.

## Supervisión de progreso

Solo SUPERVISOR puede consultar estas rutas de lectura con JWT vigente.

- `GET /api/v1/supervision/me/progreso` devuelve una lista de resúmenes o `[]` si no hay asignaciones activas.
- `GET /api/v1/supervision/me/usuarios/{usuarioId}/progreso` devuelve un resumen o 403 si la persona no está asignada.

Cada consulta vuelve a verificar el JWT y las asignaciones con usuarios mediante
`GET /internal/v1/supervision/me/asignados`. Se comprueba que el supervisor de la
respuesta interna coincide con la sesión. Si falla la comunicación se devuelve 503
sin reutilizar datos. Los IDs para la consulta individual se obtienen en el servicio
de usuarios mediante `GET /api/v1/supervision/me/usuarios`.

El resumen contiene `nombre`, `nivelRiesgo`, `preguntasRespondidas`, `preguntasTotal`,
`accionesCompletadas`, `accionesPendientes` y `porcentajeAvance`. El riesgo queda
como «Sin evaluar» hasta completar la evaluación. Con 0, 1, 2 o más de 2 respuestas
negativas el riesgo es Nulo, Bajo, Medio o Alto, respectivamente.
Cada negativa con recomendación activa genera una tarea pendiente hasta marcarla. El avance es
100 × (respondidas + recomendaciones completadas) / (total de preguntas + recomendaciones
aplicables), redondeado al entero más próximo.

Siguen bloqueadas para todos los roles las rutas históricas
`/evaluaciones/{perfilId}`, `/evaluaciones/{perfilId}/respuestas/{preguntaId}`,
`/acciones-preventivas` y `/acciones-preventivas/{id}` para sus identificadores anteriores.
La integración Android con las rutas personales queda pendiente.
