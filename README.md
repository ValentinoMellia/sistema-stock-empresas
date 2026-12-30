# Pedidos y stock entre empresas

Sistema web para que un comercio le pida mercadería a su proveedor, y que los dos vean el mismo pedido hasta que la mercadería entra al depósito.

Manual de usuario: [MANUAL.md](MANUAL.md).

## El problema y qué aporta

Almacenes, proveedores y comercios del barrio se pasan los datos en PDF por mail, que exportan e importan en un programa de escritorio. Cada lado carga lo suyo a mano, y aparecen datos pisados, duplicados, perdidos o viejos.

El control de stock no es nuevo. Lo que aporta esta solución:

- **La compra entre dos empresas es una sola operación compartida**, del pedido a la recepción. Lo que se despacha, lo que se cuenta y las diferencias quedan en un mismo lugar.
- **El código de barras une los productos.** Cada empresa los llama como quiere y, al recibir, el sistema sabe cuál es cuál.
- **Precios al día.** El proveedor cambia el precio una vez y sus clientes lo ven.

## Cómo levantarlo

Este Compose es para probar en la propia máquina, no para publicarlo: carga siempre las cuentas públicas de la demo y, salvo que se apague con `API_DOCS=false`, Swagger.

Solo hace falta Docker con Docker Compose, con Docker prendido y libres los puertos 5432, 8025, 8080 y 8081.

```bash
git clone https://github.com/ValentinoMellia/sistema-stock-empresas
cd sistema-stock-empresas
docker compose up --build
```

Está listo cuando en los registros aparece `Started BackendApplication`.

| Qué | Dirección |
|---|---|
| La aplicación | <http://localhost:8081> |
| Documentación de la API (Swagger) | <http://localhost:8080/swagger-ui.html> |
| Bandeja de mails de prueba | <http://127.0.0.1:8025> |

Por defecto, ningún mail sale a internet: todos quedan en la bandeja de prueba, incluidos los códigos y las invitaciones. La primera vez tarda más, porque descarga las imágenes y compila.

Para apagarlo, `docker compose down`. Para borrar también los datos, `docker compose down -v`.

### Cuentas de ejemplo

Todas usan la contraseña `demo-password-2026`. Son cuentas públicas, solo para probar en la propia máquina. Hay doce empresas de ejemplo (cuatro venden a otras) y 40 personas, más la cuenta de la plataforma. Los mails terminan en `.example`; en la tabla, `admin@sur.example` se abrevia `admin@sur`.

Estas son las más útiles para recorrerlo:

| Empresa | Cuentas | Qué mirar |
|---|---|---|
| Distribuidora del Centro (proveedor) | `admin@distribuidora`, `supervisor@distribuidora`, `operador@distribuidora`, `codigo@distribuidora` | Operador: pedidos para responder, stock reservado, diferencias. Supervisor: correcciones de stock y actividad. Administrador: empleados y su red. `codigo@`: ingreso con código por mail |
| Kiosco La Esquina (comercio) | `admin@kiosco`, `supervisor@kiosco`, `operador@kiosco` | Envíos para contar, pedidos y novedades de dos redes |
| Almacén Don Pepe (comercio) | `admin@almacen`, `operador@almacen` | Un pedido aceptado que espera el despacho, un envío en camino y otro con diferencias |
| Distribuidora del Sur (proveedor) | `admin@sur`, `operador@sur` | Pedidos en varios estados, un envío que vuelve a contarse porque se rechazó la diferencia y una invitación a un empleado pendiente |
| Mayorista La Cañada (proveedor) | `admin@canada` | Una red con miembros en los cuatro estados |
| Fábrica Sierra Alta (proveedor) | `operador@sierra` | Un envío rechazado, uno en camino y otro con diferencias para resolver |
| Minimercado Los Robles | `operador@robles` | Un pedido en espera para modificar, uno que se ajustó y se confirmó, y un envío con la diferencia aceptada |
| Despensa Doña Clara | `admin@dona-clara` | Invitación a una red sin responder |
| Autoservicio El Faro | `admin@faro` | Pedido ajustado para confirmar |
| Kiosco Plaza Norte | `operador@plaza` | Un producto creado al recibir mercadería |
| Almacén La Tranquera | `admin@tranquera` | No puede entrar: la empresa está suspendida |
| Plataforma | `admin@plataforma` | Ver las empresas, suspender y reactivar |

Para ver un pedido completo, conviene abrir la distribuidora en un navegador y el kiosco en otro o en una ventana privada.

Las fechas de los datos de ejemplo se calculan en la primera carga y después no se mueven. Para empezar de cero, `docker compose down -v` borra todos los datos, y el siguiente `up` los vuelve a cargar.

#### Cuenta de la plataforma

Nadie puede registrarse como administrador de la plataforma: la cuenta se crea al arrancar, con `PLATFORM_ADMIN_EMAIL` y `PLATFORM_ADMIN_PASSWORD`. En Compose ya vienen con la cuenta de la tabla.

- Para usar otra, hay que cambiar las dos variables antes de arrancar: la contraseña pública de la demo solo funciona con `admin@plataforma.example`. Con las variables vacías no se crea ninguna.
- La contraseña se toma solo al crear la cuenta. Después se cambia con «Olvidé mi contraseña».
- Arrancar con otro mail en `PLATFORM_ADMIN_EMAIL` **crea otra cuenta y no desactiva la anterior**.

### Trazas y métricas (opcional)

Grafana no se levanta por defecto. Para sumarlo:

```bash
COMPOSE_PROFILES=observability docker compose up --build
```

En PowerShell:

```powershell
$env:COMPOSE_PROFILES="observability"; docker compose up --build
```

Grafana queda en <http://localhost:3000>. Su imagen es una descarga de cerca de 1 GB, ocupa 3,8 GB en disco (medido) y usa hasta 2 GB de memoria. Es para probar y demostrar, no pide contraseña y solo se ve desde la propia máquina. Hay que usar la variable: con `--profile observability` Grafana arranca, pero la aplicación no le manda nada.

Para buscar un error: **Explore**, elegir **Tempo** y pegar el número. El número es el `traceId` de la respuesta de error, que también aparece en la consola del navegador (F12).

Para apagarlo, el mismo comando con `down`: `COMPOSE_PROFILES=observability docker compose down`. En PowerShell, la variable queda puesta en esa ventana; `Remove-Item Env:COMPOSE_PROFILES` la quita.

## Qué se construyó

- Registro de una empresa con confirmación por mail, invitación de empleados, roles (operador, supervisor y administrador), bajas, verificación en dos pasos opcional y «Olvidé mi contraseña»: al cambiarla se cierran las sesiones abiertas y llega un aviso por mail.
- Productos con stock y reserva, entradas y salidas, corrección con motivo, historial de movimientos, precios y publicación.
- Búsqueda de empresas y catálogo de cada proveedor.
- Pedidos: mandar, aceptar, rechazar, ajustar, modificar, pausar, cancelar y despachar.
- Envíos: despacho con o sin pedido, conteo, diferencias, rechazo y remito.
- Red de clientes de un proveedor, con novedades de precios y productos.
- Límite de pedidos a la API y bloqueo temporal tras varias contraseñas erradas.
- Tipo de empresa: el administrador cambia el tipo, si vende a otras y si hace entregas. Con ventas abiertas no puede dejar de vender.
- Administración de la plataforma: ver las empresas registradas, suspenderlas con un motivo y reactivarlas.
- Actividad del equipo: el supervisor y el administrador ven quién hizo cada envío, pedido, movimiento de stock y cambio de precio, filtrado por persona, fecha y tipo.
- Trazas y métricas opcionales, con Grafana.

## Qué quedó para después

Fuera del MVP: importar remitos desde PDF, conversión entre cajas y unidades, entregar un pedido en varios envíos, listas de precios por cliente, avisos de stock bajo, varios depósitos por empresa, deudas y cobros entre empresas, y facturación electrónica.

## Decisiones importantes

| Decisión | Problema que resuelve | Lo que se descartó |
|---|---|---|
| Monolito modular por función, con un paquete por área del negocio y una [prueba que impide ciclos](backend/src/test/java/com/stockempresas/ArchitectureTest.java) | Encontrar y cambiar una función sin recorrer toda la aplicación | Capas clásicas, que mezclan las funciones; hexagonal, que suma archivos para un solo servicio externo |
| El stock solo lo cambia el módulo `product`, y cada cambio escribe un movimiento en la misma transacción | Stock que cambia sin que nadie sepa por qué | Cambiarlo desde pedidos o envíos, o usar un trigger |
| Bloqueo de los productos en un orden fijo al mover stock, y versión (`@Version`) para las ediciones | Dos ventas a la vez, o dos personas guardando sobre lo mismo | Confiar solo en la versión para el stock: cada venta haría fallar una edición abierta |
| Clave de idempotencia (`Idempotency-Key`), guardada en lo que se crea, en las operaciones que un doble clic repetiría | Doble clic o respuesta perdida que duplica un envío | Una tabla aparte de operaciones procesadas |
| State: una clase por estado del pedido y del envío | Cancelar un pedido enviado no libera nada; uno aceptado, sí | `if` repetidos en cada método, o un `enum` de transiciones |
| Specification para los filtros de las listas | Combinar filtros sin una consulta por cada combinación | Una `@Query` que crece con cada filtro |
| Chain of Responsibility para reconocer el producto al recibir | Sumar un criterio sin tocar los que ya existen | Un método con los pasos adentro |
| Permisos con Spring Security en cada service, y la empresa sale siempre de la sesión | Que alguien vea o cambie datos de otra empresa | Filtros globales, o confiar en lo que manda la pantalla |
| Reintento, circuit breaker y tiempo máximo para el mail | Un servidor de mail caído deja todo esperando | Solo un tiempo máximo |
| El cambio de precio publica un evento que se guarda en la misma transacción | Que cambie el precio y se pierda la novedad | Avisar después de confirmar |
| `account` define la pregunta «¿tiene ventas abiertas?» y `purchase` la responde (inversión de dependencias) | Saber si una empresa puede dejar de vender sin que los dos módulos se usen entre sí | Que `account` consulte las tablas de pedidos |
| Actividad arma una sola lista leyendo las cuatro historias, y ningún módulo depende de ella | Ordenar y paginar juntos envíos, pedidos, stock y precios | Pedir cada historia por separado y unirlas en memoria |
| OpenTelemetry con el módulo oficial de Spring Boot, y Grafana opcional | Encontrar dónde falló o tardó un pedido a partir de su número | Sumar Grafana al arranque normal: es una descarga grande para quien solo quiere probar |
| Dos usuarios de base: uno corre las migraciones y otro usa la aplicación | Las consultas de la aplicación no pueden modificar la estructura de la base | Un solo usuario dueño de todo |

Tecnologías: Java 21, Spring Boot 4.2, PostgreSQL 18, Flyway, Angular 22, nginx, OpenTelemetry y Grafana.

## Los 8 puntos del núcleo

| Punto | Dónde está | Prueba | Cómo verlo funcionando |
|---|---|---|---|
| 1. Una transacción que escribe en varias tablas y no deja nada si falla a mitad | [ShipmentService](backend/src/main/java/com/stockempresas/shipment/ShipmentService.java) | [DispatchShipmentTest](backend/src/test/java/com/stockempresas/shipment/DispatchShipmentTest.java): `leavesNoTraceWhenTheSecondDiscountFails`, `leavesNoTraceWhenTheSecondMovementFails`, `leavesNoTraceWhenTheEventFails` | Despachar un envío: baja el stock y quedan el envío y los movimientos |
| 2. Concurrencia optimista con 409 | [Product](backend/src/main/java/com/stockempresas/product/Product.java) (`@Version`) | [ProductTest](backend/src/test/java/com/stockempresas/product/ProductTest.java): `refusesAnEditionThatStartedFromAnOldVersion`, `keepsTheFirstOfTwoSimultaneousEditions` | Editar el mismo producto en dos pestañas y guardar en las dos |
| 3. Listado paginado, filtrado y ordenado en el servidor, sin N+1 | [ProductService](backend/src/main/java/com/stockempresas/product/ProductService.java) y [ProductSpecifications](backend/src/main/java/com/stockempresas/product/ProductSpecifications.java) | [ProductListTest](backend/src/test/java/com/stockempresas/product/ProductListTest.java): `usesTheSameQueriesForOneAndForFiftyProducts`, `filtersTheList`, `sortsByEachAllowedField` | La pantalla Stock: buscar, filtrar y ordenar |
| 4. Un solo formato de error, con errores por campo | [ApiExceptionHandler](backend/src/main/java/com/stockempresas/shared/ApiExceptionHandler.java) | [ApiExceptionHandlerTest](backend/src/test/java/com/stockempresas/shared/ApiExceptionHandlerTest.java): `reportsEveryWrongFieldWithoutLoggingTheValues` | Con la sesión iniciada en la aplicación, en Swagger: `POST /api/v1/products` con `"name": ""` responde 400 y nombra el campo en `errors` |
| 5. Autenticación con roles y una acción que un rol no puede hacer (403) | [StockService](backend/src/main/java/com/stockempresas/product/StockService.java), corregir stock: `@PreAuthorize("hasRole('SUPERVISOR')")` | [StockCorrectionTest](backend/src/test/java/com/stockempresas/product/StockCorrectionTest.java): `doesNotLetAnOperatorCorrect` | El operador no puede corregir stock; el supervisor sí |
| 6. Esquema con migraciones versionadas | [db/migration](backend/src/main/resources/db/migration) (Flyway) | [AccountsMigrationTest](backend/src/test/java/com/stockempresas/AccountsMigrationTest.java): `migrationCreatesAccountTablesOnAnEmptyDatabase` | Se aplican solas al levantar |
| 7. Pruebas de integración contra el mismo motor | [TestcontainersConfiguration](backend/src/test/java/com/stockempresas/TestcontainersConfiguration.java): `postgres:18-alpine`, la misma imagen que Compose | Las pruebas con base de datos la usan | `./mvnw verify` |
| 8. Un solo comando, con datos y usuarios de ejemplo | [compose.yaml](compose.yaml) y [db/demo](backend/src/main/resources/db/demo) | [DemoDataTest](backend/src/test/java/com/stockempresas/DemoDataTest.java): `everyUserHasTheDocumentedPassword`. [DemoWorldTest](backend/src/test/java/com/stockempresas/DemoWorldTest.java): `hasTwelveCompaniesFourOfThemSelling` | `docker compose up --build` |

## Cómo correr las pruebas

Servidor (Java 21 y Docker prendido; las pruebas levantan su propio PostgreSQL):

```bash
cd backend
./mvnw verify
```

En PowerShell o cmd, `.\mvnw.cmd verify`.

Web (Node 24):

```bash
cd frontend
npm ci
npx ng test --watch=false
```

GitHub Actions corre las dos en cada pull request.

## Límites conocidos

- Modificar un pedido sin cambiar nada igual queda anotado en su historial.
- Por la API se puede «ajustar» un pedido sin bajar ninguna cantidad, y queda como ajustado.
- Si un despacho se confirma justo mientras se abre el detalle de un pedido, puede verse «Aceptado» con un envío en camino. Se corrige al recargar.
- Si al recibir o devolver mercadería el stock superaría el máximo, el mensaje de error no siempre señala el renglón correcto.
- Si dos cambios sobre un producto se traban en la base, al editarlo puede responder que otra persona lo modificó en lugar de pedir que se reintente.
- Invitar otra vez a una persona dada de baja no la reactiva.
- Con el límite de pedidos agotado, cerrar sesión también hay que reintentarlo.
- Buscar pedidos o envíos por el nombre de la otra empresa fallaría si coincidieran más de 32.000 empresas.
- Una dirección mal formada que rechaza el servidor antes de llegar a la aplicación responde 400 con otro formato de error.
- La Content-Security-Policy de la web hoy solo impide mostrarla dentro de un marco.
- El servidor recibe también la clave del usuario dueño de la base, para correr las migraciones al arrancar.
- Para publicarlo detrás de un proxy con HTTPS habría que sacar los datos de ejemplo, cambiar las claves de la base, no publicar el puerto 8080, marcar la cookie como `Secure` y revisar el límite de pedidos por conexión.
- Los códigos que se mandan por mail viven en memoria: si el servidor se reinicia, hay que pedir otro.
- Un pedido abierto con una empresa suspendida impide dejar de vender hasta que la reactiven.
- Si dos administradores guardan a la vez los datos de la empresa, queda lo último.
- Una operación que ya empezó puede terminar aunque en ese momento suspendan a la empresa.
- En Actividad, el despacho de un pedido figura en «Envíos» y no en «Pedidos».
- Actividad oculta el nombre de las personas de la otra empresa, pero el recorrido del envío sí lo muestra.
- Con decenas de miles de envíos, Actividad sin filtrar por persona se pondría más lenta.

## Uso de IA

Usé la IA para el código y para el flujo de trabajo. Yo planifiqué, especifiqué, revisé el código y probé las funcionalidades.

| Herramienta | Para qué |
|---|---|
| **Claude Code**, con Claude Opus 5.6 y Sonnet 5.6 | Código: escribir la aplicación, las pruebas y la documentación. Flujo de trabajo: investigar, proponer planes y revisar cada cambio en una sesión distinta de la que lo escribió |
| **Orca** | Flujo de trabajo: varios agentes en paralelo, cada uno en su rama |
| **Figma**, con ayuda de la IA | Bocetos de las pantallas |

**Un ejemplo de algo que corregí.** Para reconocer el producto al recibir un envío, la IA propuso reemplazar la cadena de responsabilidad (Chain of Responsibility) por un solo método, porque quedaban dos pasos y es más fácil de explicar. Mantuve la cadena: quiero poder sumar criterios sin tocar los que ya existen. Se ve en [ProductMatcher](backend/src/main/java/com/stockempresas/product/ProductMatcher.java): cada paso es una clase, y el orden se escribe en un solo lugar.
