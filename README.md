# Backend Rincón Sur

Abre esta carpeta en **Visual Studio Code** con JDK 21, Maven y las extensiones de Java y Spring Boot. El `pom.xml` de la raíz permite compilar todo el backend. Cada módulo tiene su propio `pom.xml`, aplicación Spring Boot y configuración. Android se abre por separado en Android Studio.

| Módulo | Puerto | Responsabilidad y datos |
|---|---:|---|
| `eureka-server` | 8761 | Descubrimiento de servicios |
| `api-gateway` | 8080 | Entrada de Retrofit y rutas `lb://` |
| `auth-service` | 8081 | Inicio de sesión, JWT y contraseñas. Esquema `rinconsur_auth` |
| `user-service` | 8082 | Cuentas, perfiles y su auditoría. Esquema `rinconsur_usuarios` |
| `operations-service` | 8083 | Accesos, jornada, sesiones, conteos e indicadores. Esquema `rinconsur_operaciones` |
| `notification-service` | 8084 | Entrega de códigos de recuperación y contraseñas temporales por SMTP |

Auth consulta usuarios y solicita correo con WebClient. Operations usa WebClient para verificar la sesión y consultar observadores. Los clientes resuelven los servicios por nombre con Eureka. Los servicios conservan las rutas existentes de Retrofit y la autenticación por portador.

## Arranque con XAMPP

1. Inicia MySQL 8.0.19 o posterior, o el MariaDB de XAMPP. Importa [local/xampp/crear-bases.sql](local/xampp/crear-bases.sql) desde phpMyAdmin o el cliente `mysql`. Flyway crea las tablas al arrancar. Los valores locales predeterminados son `127.0.0.1:3306`, usuario `root` y contraseña vacía. Si XAMPP usa otros valores, exporta `MYSQL_PORT`, `MYSQL_USER` y `MYSQL_PASSWORD` antes del arranque.
2. Ejecuta `mvn clean verify` en esta carpeta.
3. Ejecuta `bash local/start.sh` en macOS o en Git Bash en Windows. Windows debe tener Java, Maven, OpenSSL y curl disponibles en la terminal. Las claves JWT y el token interno se crean en `.local/`. Los registros de ejecución quedan en esa misma carpeta.
4. Abre `http://127.0.0.1:8761/` y espera que se registren los servicios. Desde el PC servidor comprueba `http://127.0.0.1:8080/health/services/auth` y las rutas equivalentes para `users`, `operations` y `notifications`.
5. Para conectar clientes en otros PC de la red, inicia con `GATEWAY_BIND=0.0.0.0 bash local/start.sh`. La URL de Retrofit es `http://IP_DEL_SERVIDOR:8080/`.

Puedes asignar una conexión y credenciales distintas a cada servicio con los prefijos `AUTH_DB_`, `USUARIOS_DB_` y `OPERACIONES_DB_` y los sufijos `URL`, `USERNAME` y `PASSWORD`.

## OpenAPI y contratos

En el PC servidor, abre `http://127.0.0.1:8081/swagger-ui/index.html` para Auth y `http://127.0.0.1:8083/swagger-ui/index.html` para Operations. Cada servicio funcional también publica `/v3/api-docs` en su propio puerto. Los endpoints internos de usuarios, credenciales y correo se usan entre servicios y están protegidos por el token interno.

| Ruta en el Gateway | Uso |
|---|---|
| `POST /api/v1/auth/login`, `GET /api/v1/auth/me` | Sesión y rol |
| `/api/v1/auth/perfil`, `/api/v1/auth/contrasena`, `/api/v1/auth/recuperacion` | Perfil y contraseña |
| `/api/v1/auth/admin/usuarios/**` | Listado, alta, edición, estado y auditoría de cuentas |
| `/api/v1/operations/accesos`, `/api/v1/operations/observadores`, `/api/v1/operations/configuracion` | Catálogo y jornada |
| `/api/v1/operations/sesiones/**` | Programación, estados y observaciones |
| `/api/v1/operations/compradores`, `/api/v1/operations/compradores/conteo`, `/api/v1/operations/estadisticas/diarias` | Caja y estadísticas diarias |
| `GET /api/v1/operations/dashboard`, `GET /api/v1/operations/auditoria` | Indicadores e historial administrativo |

## Cuenta inicial y pruebas

Con los servicios arriba, desde `backend` en otra terminal:

```sh
export INTERNAL_SERVICE_TOKEN="$(cat .local/service-token)"
python3 local/probar.py admin@example.cl --crear --rol ADMINISTRADOR
```

La herramienta solicita la contraseña. Crea los demás roles desde Administración. Para probar con cuentas descartables y una instancia dedicada de XAMPP, ejecuta `python3 local/probar_operaciones.py`. Con SMTP configurado y dos buzones de prueba autorizados sin cuentas previas, ejecuta `python3 local/probar_cuentas.py buzón-admin@dominio buzón-empleado@dominio /ruta/foto.jpg`. La prueba solicita en la terminal la contraseña temporal y el código recibidos en los buzones para comprobar el flujo completo. La prueba de operaciones modifica la jornada de la instancia y crea registros. Comprueba que el inicio y los registros anticipados se rechazan, que se admiten sesiones consecutivas y que las reservas concurrentes respetan la disponibilidad.

`mvn clean verify` ejecuta las pruebas JUnit y produce los informes JaCoCo en los módulos con pruebas. Los informes completos muestran la cobertura alcanzada por módulo y permiten revisar las líneas faltantes.

Para medir la prueba HTTP aparte, inicia con `JACOCO_AGENT=/ruta/org.jacoco.agent-0.8.14-runtime.jar bash local/start.sh`. Detén el backend después de la prueba y genera el informe del módulo con `mvn -f operations-service/pom.xml jacoco:report -Djacoco.dataFile=target/jacoco-integracion.exec`.

## Correo y fotos

| Variable | Configuración |
|---|---|
| `SMTP_HOST` | Servidor SMTP de tu proveedor. |
| `SMTP_PORT` | Puerto del proveedor. El predeterminado es `587`. |
| `SMTP_USER` | Nombre de usuario SMTP asignado por el proveedor. |
| `SMTP_PASSWORD` | Contraseña de aplicación o credencial SMTP emitida por el proveedor. |
| `SMTP_FROM` | Correo remitente autorizado para esa credencial. |
| `SMTP_AUTH` | `true` por defecto. Usa `false` si el relay está configurado para aceptar conexiones sin autenticación SMTP. |
| `SMTP_STARTTLS`, `SMTP_SSL` | Usa `true` y `false` respectivamente para STARTTLS en el puerto 587. Con TLS implícito en el puerto 465, usa `false` y `true`. |
| `SMTP_HEALTH_ENABLED` | `false` por defecto. Usa `true` para incluir la conexión SMTP en la salud de notificaciones. |
| `INTERNAL_SERVICE_TOKEN` | Token compartido por los servicios internos. `local/start.sh` prepara uno localmente. |
| `PROFILE_PHOTOS_DIR` | Directorio privado, persistente y escribible por `user-service`. Por defecto es `./var/profile-photos`. Monta el mismo directorio en todas las instancias de usuarios si hay más de una. |

Inyecta `SMTP_PASSWORD` desde el gestor de secretos del servidor o mediante una variable exportada en la sesión de arranque. En Bash puedes ingresarla sin mostrarla con `read -r -s -p "Contraseña SMTP: " SMTP_PASSWORD; export SMTP_PASSWORD`. Guarda el directorio de fotos junto con los respaldos de MySQL. Las referencias se guardan en `usuarios.foto_archivo`, y `usuarios.foto` conserva el contenido anterior. Los archivos reemplazados se conservan en disco.

Comprueba la salud de los servicios desde el servidor:

```sh
for servicio in auth users operations notifications; do
  curl -fsS "http://127.0.0.1:8080/health/services/$servicio"
done
```

## Contrato para Android

Las rutas se consumen por el Gateway mediante JSON. Envía `Authorization: Bearer <accessToken>` en las rutas autenticadas. El emulador Android usa `http://10.0.2.2:8080/` para llegar al equipo anfitrión. Un dispositivo físico usa la dirección del servidor.

| Método y ruta | Solicitud | Éxito |
|---|---|---|
| `POST /api/v1/auth/login` | `{correo, contrasena}`. Pública. | `200`, `{accessToken, tokenType, expiresIn, usuario}`. `expiresIn` en segundos. |
| `GET /api/v1/auth/me` | JWT de la cuenta. | `200`, objeto de usuario. |
| `GET /api/v1/auth/admin/usuarios` | ADMINISTRADOR. Filtros opcionales `buscar` (nombre, apellido o correo), `rol`, `activo=true\|false`. `pagina` empieza en cero y el tamaño sigue siendo 20. | `200`, `{usuarios, pagina, totalPaginas, totalUsuarios}` después de filtrar. |
| `POST /api/v1/auth/admin/usuarios` | JWT de administrador. `{nombre, apellido, correo, rol, telefono?}`. | `201`, objeto de usuario activo tras aceptación SMTP. |
| `PUT /api/v1/auth/admin/usuarios/{id}` | JWT de administrador. Mismo cuerpo que en el alta. Si se omite `telefono`, conserva el valor anterior. | `200`, objeto de usuario. |
| `PUT /api/v1/auth/admin/usuarios/{id}/estado` | JWT de administrador. `{activo}`. | `200`, objeto de usuario. |
| `DELETE /api/v1/auth/admin/usuarios/{id}` | ADMINISTRADOR. Sin cuerpo. | `204`, sin cuerpo. |
| `GET /api/v1/auth/perfil` | JWT de la cuenta. | `200`, objeto de usuario con `telefono` y `foto`. |
| `PUT /api/v1/auth/perfil` | JWT de la cuenta. `{nombre, apellido, correo, telefono, foto}`. | `200`, perfil actualizado. |
| `POST /api/v1/auth/recuperacion` | `{correo}`. Pública. | `202`, cuerpo vacío. La respuesta confirma que se aceptó la solicitud para procesamiento. |
| `PUT /api/v1/auth/recuperacion` | `{codigo, nueva}`. Pública. | `204`, cuerpo vacío. Código de seis dígitos como cadena, vigente hasta 15 minutos y de un solo uso. Devuelve `429` al alcanzar el límite. |
| `PUT /api/v1/auth/contrasena` | JWT de la cuenta. `{actual, nueva}`. | `204`, cuerpo vacío. La próxima sesión requiere iniciar sesión nuevamente. |
| `GET /api/v1/operations/sesiones?historial=false` | JWT. `historial=true` filtra finalizadas y canceladas. | `200`, lista de sesiones con conteos. El observador ve sus sesiones. |
| `POST /api/v1/operations/sesiones/{id}/registros` | JWT del observador asignado. `{id, categoria, rangoEdad}`. El `id` del cuerpo es el UUID del registro. | `200`, sesión con conteos actualizados. |
| `GET /api/v1/operations/accesos` | ADMINISTRADOR, SUPERVISOR u OBSERVADOR. Filtros opcionales `buscar` (nombre) y `activo`. | `200`, lista de `{id, nombre, activo}`. Solo ADMINISTRADOR puede consultar inactivos. |
| `DELETE /api/v1/operations/accesos/{id}` | ADMINISTRADOR. UUID del acceso y sin cuerpo. | `204`, sin cuerpo. Devuelve `409` si hay una sesión en curso. |
| `POST /api/v1/operations/compradores` | CAJERO. `{id, rangoEdad}` con UUID generado en Android. | `200`, `{id, cajeroId, rangoEdad, registrada}`. El servidor obtiene `cajeroId` del JWT y devuelve la fecha y hora en UTC. |
| `GET /api/v1/operations/compradores/dashboard` | CAJERO. Sin cuerpo ni parámetros. Usa el día local actual de la tienda. | `200`, `DashboardCaja` con los totales de la tienda y las compras propias. |
| `GET /api/v1/operations/compradores/conteo?fecha=2026-12-06` | CAJERO. Fecha local opcional `YYYY-MM-DD`. | `200`, `ConteoCaja` con las compras del cajero autenticado. |
| `GET /api/v1/operations/estadisticas/diarias?fecha=2026-12-06` | ADMINISTRADOR o SUPERVISOR. Fecha local opcional `YYYY-MM-DD`. | `200`, `EstadisticaDiaria` de todos los accesos de la tienda. |
| `GET /api/v1/operations/dashboard` | JWT. | `200`, tablero con estadísticas ampliadas. Conserva sus campos y agrupaciones existentes. |

Las observaciones conservan `VISITA`, `TRANSITO` y `NO_DETERMINADO`. Una observación nueva exige que la sesión esté `EN_CURSO`. `rangoEdad` es obligatorio en `VISITA` y se puede omitir o enviar como `null` en las demás categorías. Un UUID repetido con datos idénticos devuelve éxito aunque la sesión se haya cerrado. Cambiar la sesión, la categoría o el rango para ese UUID devuelve `409`.

La operación anterior `POST /api/v1/operations/sesiones/{id}/compradores` se reemplaza por `POST /api/v1/operations/compradores`. Para reintentar, CAJERO debe conservar el UUID y el rango. Reutilizar un UUID con otro cajero o rango devuelve `409`. Las compras históricas conservan su sesión original y no tienen cajero asignado. Aparecen en la estadística de tienda y en sus conteos históricos de sesión. Las compras nuevas se consultan en caja y estadística diaria.

Si omites `fecha` se usa el día actual en `STORE_TIME_ZONE` (predeterminado `America/Santiago`). El intervalo va de la medianoche local inclusive a la siguiente medianoche exclusiva. La visita histórica sin fecha individual se agrupa por el día local de inicio de su sesión. Para compras históricas y nuevas se usa la fecha de registro.

| `rangoEdad` | Etiqueta |
|---|---|
| `EDAD_0_17` | 0 a 17 años |
| `EDAD_18_29` | 18 a 29 años |
| `EDAD_30_44` | 30 a 44 años |
| `EDAD_45_59` | 45 a 59 años |
| `EDAD_60_80` | 60 a 80 años |
| `EDAD_81_MAS` | 81 años o más |

**Usuarios y fotos.** El objeto de usuario contiene `id`, `nombre`, `apellido`, `correo`, `rol` y `activo`. Los roles admitidos son `ADMINISTRADOR`, `SUPERVISOR`, `OBSERVADOR` y `CAJERO`. La lista de roles de los JWT nuevos incluye el rol de la cuenta. El backend recorta los espacios de los nombres y apellidos. Nombre, apellido y correo son obligatorios al crear o editar. El teléfono opcional se guarda con nueve dígitos nacionales. Por ejemplo, `+56 9 1234 5678` se guarda como `912345678`. En una edición, un teléfono omitido o nulo conserva el anterior y una cadena vacía lo borra. Para mostrar una foto, decodifica `foto` de Base64 a JPEG usando el cliente existente. Para conservarla en un PUT, reenvía el valor recibido. Un valor nulo o ausente quita la foto visible. Una imagen nueva debe ser JPEG en Base64, sin prefijo `data:`, con hasta 350.000 caracteres codificados, 262.500 bytes decodificados y 4.000.000 píxeles. Las respuestas de perfil llevan `Cache-Control: no-store`.

**Contraseñas.** Las nuevas requieren 8 caracteres como mínimo, una mayúscula y dos dígitos como mínimo y hasta 72 bytes UTF-8. En el alta, el servidor genera y envía una contraseña temporal de exactamente ocho caracteres con al menos una mayúscula, una minúscula y dos dígitos. El cliente solo recibe los datos de la cuenta. Si SMTP falla, la cuenta queda pendiente e inactiva y se devuelve `503`. Repite los mismos datos del alta después de resolver el fallo para continuar sin crear un duplicado. Una cuenta ya activa con ese correo devuelve `409`. La recuperación procesa el correo en segundo plano. Presenta `202` como solicitud recibida, también para correos desconocidos, inactivos o solicitudes recientes. Si la cola está ocupada, el endpoint puede devolver `503`. Se permite una emisión por cuenta cada 60 segundos, hasta 30 solicitudes globales por minuto y 20 intentos globales de restablecimiento por cinco minutos. El límite devuelve `429`. El código se guarda como una huella HMAC-SHA-256. `RECOVERY_CODE_SECRET` es opcional y usa `INTERNAL_SERVICE_TOKEN` si se omite. El secreto debe tener al menos 32 bytes y ser igual en las instancias de Auth. Activar el nuevo contrato o rotar el secreto invalida los códigos emitidos anteriormente. En el perfil y en recuperación, reutilizar la contraseña actual devuelve `400` con «La nueva contraseña no puede ser igual a la contraseña actual». En recuperación esa validación deja el código disponible hasta que caduque o el cambio se complete. En Android, valida el código con `[0-9]{6}` y envíalo como cadena para conservar los ceros iniciales. Despliega Auth y Notifications con el mismo contrato de código.

**Estadísticas.** `Sesion` contiene `id`, `accesoId`, `acceso`, `observadorId`, `observador`, `inicio`, `fin`, `estado`, `actualizada` y `conteo`. `Dashboard` contiene `totalSesiones`, `programadas`, `enCurso`, `finalizadas`, `canceladas`, `conteo`, `porAcceso`, `porObservador`, `usuariosActivos`, `observadores`, `supervisores`, `accesosActivos` y `actividad`. Cada grupo conserva `{id, nombre, sesiones, conteo}`. Cada `conteo` incluye todos los rangos en el orden de la tabla, aun con cero registros. `total` sigue contando las observaciones de las tres categorías. `totalVisitas` incluye las visitas históricas sin edad, también informadas mediante `visitasSinRangoEdad`. Los compradores del tablero de sesiones son los históricos vinculados a ellas. Para comparar visitas y todos los compradores, usa `estadisticas/diarias`. Cada rango y el total estiman `max(0, visitas - compradores)` sobre sus propios conteos. Por eso el total puede diferir de la suma de las estimaciones por rango. `inconsistenciaConteo` indica que algún rango tiene más compradores que visitas. Las visitas sin rango entran en el total de visitas. Estos conteos describen grupos de edad.

El dashboard de administrador y supervisor agrega `jornada: {estadistica, programadas, enCurso, finalizadas}`. Las sesiones de la jornada se agrupan por el día local de su inicio programado. `estadistica` contiene el mismo objeto que `GET /api/v1/operations/estadisticas/diarias`, ahora con `totalPersonasRegistradas` y `totalNoDeterminados`. El administrador recibe además `directorio: {administradores, supervisores, observadores, cajeros, usuariosActivos, usuariosInactivos, accesosActivos, accesosInactivos}`. Los totales por rol incluyen las cuentas activas e inactivas del directorio. Los registros eliminados quedan fuera. Los campos anteriores del dashboard mantienen su significado. `jornada` vale `null` para observador y `directorio` vale `null` para supervisor y observador.

Para programación y reprogramación, dos sesiones del mismo observador se superponen si sus intervalos se cruzan. El fin exacto de una puede ser el inicio de otra. Las canceladas quedan fuera de la comprobación y la edición excluye la propia sesión. El servidor bloquea el inicio y las observaciones nuevas antes de la hora programada. El conflicto devuelve `409`, por ejemplo `La sesión comienza a las 18:00`.

**Errores.** Auth devuelve `{mensaje, errores}` para fallos manejados, con errores por campo si corresponde. Operations devuelve `{status, message, timestamp}`. Los estados relevantes para Android son `400` para datos inválidos, `401` para una sesión que requiere autenticación, `403` para rol insuficiente, `404` para recursos fuera del alcance del usuario o inexistentes, `409` para conflicto y `503` para servicios temporalmente indisponibles.

### Permisos y eliminación

| Rol | Operaciones |
|---|---|
| ADMINISTRADOR | Gestiona usuarios, accesos y jornada. Puede reprogramar y cancelar sesiones y consultar auditoría y estadísticas diarias. |
| SUPERVISOR | Programa, reprograma y cancela sesiones. Consulta observadores, accesos activos y estadísticas diarias. |
| OBSERVADOR | Inicia y finaliza sus sesiones. Registra y consulta sus observaciones. |
| CAJERO | Registra compradores de toda la tienda, consulta sus propios conteos diarios y lee el resumen agregado de la jornada. |

La baja de usuario lo oculta del directorio y bloquea login, recuperación y el uso de sus tokens vigentes en los servicios. Conserva el historial y agrega `USUARIO_ELIMINADO` a la auditoría. La cuenta propia y el último administrador activo están protegidos. El correo conserva su unicidad. La baja de acceso también es lógica y registra `ACCESO_ELIMINADO`. Una sesión programada para un acceso eliminado se puede reprogramar o cancelar y solo puede iniciarse después de reprogramarse a un acceso disponible. El nombre del acceso original se conserva para el historial y sigue reservado.

### Ejemplos

Alta de cuenta `POST /api/v1/auth/admin/usuarios`, solicitud y respuesta `201`.

```json
{"nombre":"María José","apellido":"O’Connor-Pérez","correo":"maria@example.test","rol":"CAJERO"}
```

```json
{"id":42,"nombre":"María José","apellido":"O’Connor-Pérez","correo":"maria@example.test","rol":"CAJERO","activo":true}
```

Perfil `PUT /api/v1/auth/perfil`. Esta solicitud quita la foto visible. El perfil de respuesta contiene los mismos datos junto con `id`, `rol` y `activo`.

```json
{"nombre":"María José","apellido":"O’Connor-Pérez","correo":"maria@example.test","telefono":"+56912345678","foto":null}
```

Contraseñas. Ejemplos de cuerpos para solicitar recuperación, restablecer y cambiar desde una sesión, respectivamente.

```json
{"correo":"maria@example.test"}
```

```json
{"codigo":"012345","nueva":"NuevaClave27!"}
```

```json
{"actual":"ClaveAnterior","nueva":"OtraClave38!"}
```

Registro de visita `POST /api/v1/operations/sesiones/{id}/registros`.

```json
{"id":"b16a66d8-5067-46ee-b9eb-0282067e3eb9","categoria":"VISITA","rangoEdad":"EDAD_60_80"}
```

Registro de comprador `POST /api/v1/operations/compradores`, solicitud y respuesta `200`.

```json
{"id":"ccd96622-59ac-4b84-8dbc-9f40080abcff","rangoEdad":"EDAD_60_80"}
```

```json
{"id":"ccd96622-59ac-4b84-8dbc-9f40080abcff","cajeroId":42,"rangoEdad":"EDAD_60_80","registrada":"2026-12-06T19:15:00Z"}
```

Ejemplo de `conteo` dentro del historial de una sesión.

```json
{
  "transito": 2,
  "visita": 3,
  "noDeterminado": 0,
  "total": 5,
  "totalVisitas": 3,
  "totalCompradores": 1,
  "visitasSinRangoEdad": 0,
  "porRangoEdad": [
    {"rangoEdad":"EDAD_0_17","visitas":0,"compradores":0},
    {"rangoEdad":"EDAD_18_29","visitas":0,"compradores":0},
    {"rangoEdad":"EDAD_30_44","visitas":0,"compradores":0},
    {"rangoEdad":"EDAD_45_59","visitas":0,"compradores":0},
    {"rangoEdad":"EDAD_60_80","visitas":3,"compradores":1},
    {"rangoEdad":"EDAD_81_MAS","visitas":0,"compradores":0}
  ]
}
```

#### Dashboard de caja para la jornada actual

Envía `GET /api/v1/operations/compradores/dashboard` con `Authorization: Bearer <accessToken>` de CAJERO. La consulta no recibe cuerpo ni parámetros. Devuelve `200 OK`, `401` por sesión ausente o inválida, `403` para otros roles o `503` si identidad no está disponible.

`fecha` usa `YYYY-MM-DD` y `zona` contiene la zona IANA configurada por `STORE_TIME_ZONE`, con `America/Santiago` por defecto. El intervalo va de la medianoche local inclusive a la siguiente medianoche exclusiva. Las sesiones se agrupan por su inicio programado. `sesionesRealizadas` cuenta las `FINALIZADA` y `sesionesEnCurso` cuenta las `EN_CURSO`.

`totalPersonasRegistradas` suma visitas, tránsito y no determinados. `totalCompradores` incluye las compras históricas y las de todos los cajeros dentro del día. `totalCompradoresPropios` se calcula con la identidad autenticada. `totalNoCompradoresEstimados` es `max(0, totalVisitas - totalCompradores)`. La respuesta contiene totales agregados y ningún identificador personal. Todos los conteos son enteros de 64 bits y valen cero cuando no hay registros.

```json
{
  "fecha": "2026-11-20",
  "zona": "America/Santiago",
  "sesionesRealizadas": 4,
  "sesionesEnCurso": 2,
  "totalPersonasRegistradas": 20,
  "totalVisitas": 12,
  "totalTransito": 5,
  "totalNoDeterminados": 3,
  "totalCompradores": 4,
  "totalNoCompradoresEstimados": 8,
  "totalCompradoresPropios": 2
}
```

Ejemplo de `ConteoCaja`.

```json
{
  "fecha":"2026-12-06",
  "zona":"America/Santiago",
  "cajeroId":42,
  "totalCompradores":3,
  "porRangoEdad":[
    {"rangoEdad":"EDAD_0_17","compradores":0},
    {"rangoEdad":"EDAD_18_29","compradores":0},
    {"rangoEdad":"EDAD_30_44","compradores":0},
    {"rangoEdad":"EDAD_45_59","compradores":0},
    {"rangoEdad":"EDAD_60_80","compradores":3},
    {"rangoEdad":"EDAD_81_MAS","compradores":0}
  ]
}
```

Ejemplo de `EstadisticaDiaria`.

```json
{
  "fecha":"2026-12-06",
  "zona":"America/Santiago",
  "totalPersonasRegistradas":20,
  "totalVisitas":12,
  "totalTransito":5,
  "totalNoDeterminados":3,
  "totalCompradores":4,
  "totalNoCompradoresEstimados":8,
  "visitasSinRangoEdad":2,
  "inconsistenciaConteo":true,
  "porRangoEdad":[
    {"rangoEdad":"EDAD_0_17","visitas":0,"compradores":0,"noCompradoresEstimados":0,"inconsistenciaConteo":false},
    {"rangoEdad":"EDAD_18_29","visitas":0,"compradores":0,"noCompradoresEstimados":0,"inconsistenciaConteo":false},
    {"rangoEdad":"EDAD_30_44","visitas":0,"compradores":1,"noCompradoresEstimados":0,"inconsistenciaConteo":true},
    {"rangoEdad":"EDAD_45_59","visitas":0,"compradores":0,"noCompradoresEstimados":0,"inconsistenciaConteo":false},
    {"rangoEdad":"EDAD_60_80","visitas":10,"compradores":3,"noCompradoresEstimados":7,"inconsistenciaConteo":false},
    {"rangoEdad":"EDAD_81_MAS","visitas":0,"compradores":0,"noCompradoresEstimados":0,"inconsistenciaConteo":false}
  ]
}
```

Ejemplo de `directorio` en la respuesta administrativa.

```json
{"administradores":1,"supervisores":2,"observadores":3,"cajeros":2,"usuariosActivos":7,"usuariosInactivos":1,"accesosActivos":2,"accesosInactivos":1}
```

### Migraciones

- `auth-service/V3__limites_recuperacion.sql` crea los contadores globales de solicitudes e intentos.
- `user-service/V4__alta_y_foto_perfil.sql` agrega la referencia de foto y el estado de alta pendiente, inicialmente falso.
- `operations-service/V5__edades_y_compradores.sql` agrega el rango de edad anulable para registros existentes y crea la tabla de compradores con UUID único y referencia a la sesión.

- `user-service/V5__cajero_y_eliminacion_usuarios.sql` amplía los roles y agrega el estado de eliminación lógica del usuario.
- `operations-service/V6__caja_diaria_y_eliminacion_accesos.sql` agrega la fecha por observación, la baja del acceso y la identidad de caja a las compras nuevas.

La ruta interna `POST /internal/notifications/temporary-password` recibe `{correo, contrasena}`. La ruta existente `POST /internal/notifications/password-reset` recibe `{correo, codigo}`. Ambas requieren `X-Service-Token` y devuelven `204` tras la aceptación por SMTP. El Gateway solo expone las rutas públicas de la tabla.

Ejemplo de un error de validación de cuenta con HTTP `400`.

```json
{"mensaje":"Revisa los datos ingresados","errores":{"nombre":"Usa solo letras, espacios, guiones y apóstrofes"}}
```
