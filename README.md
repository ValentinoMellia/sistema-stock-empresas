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

Este Compose es para probar en la propia máquina, no para publicarlo: carga siempre las cuentas públicas de la demo y, salvo que se apague, Swagger.

Hace falta Docker con Docker Compose. Desde la carpeta del repositorio:

```bash
docker compose up --build
```

| Qué | Dirección |
|---|---|
| La aplicación | <http://localhost:8081> |
| Documentación de la API (Swagger) | <http://localhost:8080/swagger-ui.html> |
| Bandeja de mails de prueba | <http://127.0.0.1:8025> |

Ningún mail sale a internet: todos quedan en la bandeja de prueba, incluidos los códigos y las invitaciones. La primera vez tarda más, porque descarga las imágenes y compila.

Para apagarlo, `docker compose down`. Para borrar también los datos, `docker compose down -v`.

### Cuentas de ejemplo

Todas usan la contraseña `demo-password-2026`. Son cuentas públicas, solo para probar en la propia máquina.

| Empresa | Mail | Rol |
|---|---|---|
| Distribuidora del Centro (proveedor) | `admin@distribuidora.example` | Administrador |
| Distribuidora del Centro | `supervisor@distribuidora.example` | Supervisor |
| Distribuidora del Centro | `operador@distribuidora.example` | Operador |
| Distribuidora del Centro | `codigo@distribuidora.example` | Operador con verificación en dos pasos (el código llega a la bandeja) |
| Kiosco La Esquina (comercio) | `admin@kiosco.example` | Administrador |
| Almacén Don Pepe (comercio) | `admin@almacen.example` | Administrador |

Para ver un pedido completo, conviene abrir la distribuidora en un navegador y el kiosco en otro o en una ventana privada.

## Qué se construyó

- Registro de una empresa con confirmación por mail, invitación de empleados, roles (operador, supervisor y administrador), bajas y verificación en dos pasos opcional.
- Productos con stock y reserva, entradas y salidas, corrección con motivo, historial de movimientos, precios y publicación.
- Búsqueda de empresas y catálogo de cada proveedor.
- Pedidos: mandar, aceptar, rechazar, ajustar, modificar, pausar, cancelar y despachar.
- Envíos: despacho con o sin pedido, conteo, diferencias, rechazo y remito.
- Red de clientes de un proveedor, con novedades de precios y productos.
- Límite de pedidos a la API y bloqueo temporal tras varias contraseñas erradas.

## Qué quedó para después

**Pendiente dentro del MVP.** Estas tres pantallas ya están en la web, pero el servidor todavía no tiene las operaciones, así que hoy no funcionan:

- Cambiar el tipo de empresa y si vende a otras.
- Administración de la plataforma: ver las empresas registradas, suspenderlas y reactivarlas.
- Actividad del equipo: quién hizo cada cosa.

También están pendientes las trazas y métricas.

**Fuera del MVP:** recuperar o cambiar la contraseña, importar remitos desde PDF, conversión entre cajas y unidades, entregar un pedido en varios envíos, listas de precios por cliente, avisos de stock bajo, varios depósitos por empresa, deudas y cobros entre empresas, y facturación electrónica.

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
| Dos usuarios de base: uno corre las migraciones y otro usa la aplicación | La aplicación no puede modificar la estructura de la base | Un solo usuario dueño de todo |

Tecnologías: Java 21, Spring Boot 4.2, PostgreSQL 18, Flyway, Angular 22 y nginx.

## Los 8 puntos del núcleo

| Punto | Dónde está | Prueba | Cómo verlo funcionando |
|---|---|---|---|
| 1. Una transacción que escribe en varias tablas y no deja nada si falla a mitad | [ShipmentService](backend/src/main/java/com/stockempresas/shipment/ShipmentService.java) | [DispatchShipmentTest](backend/src/test/java/com/stockempresas/shipment/DispatchShipmentTest.java): `leavesNoTraceWhenTheSecondDiscountFails`, `leavesNoTraceWhenTheSecondMovementFails`, `leavesNoTraceWhenTheEventFails` | Despachar un envío: baja el stock y quedan el envío y los movimientos |
| 2. Concurrencia optimista con 409 | [Product](backend/src/main/java/com/stockempresas/product/Product.java) (`@Version`) | [ProductTest](backend/src/test/java/com/stockempresas/product/ProductTest.java): `refusesAnEditionThatStartedFromAnOldVersion`, `keepsTheFirstOfTwoSimultaneousEditions` | Editar el mismo producto en dos pestañas y guardar en las dos |
| 3. Listado paginado, filtrado y ordenado en el servidor, sin N+1 | [ProductService](backend/src/main/java/com/stockempresas/product/ProductService.java) y [ProductSpecifications](backend/src/main/java/com/stockempresas/product/ProductSpecifications.java) | [ProductListTest](backend/src/test/java/com/stockempresas/product/ProductListTest.java): `usesTheSameQueriesForOneAndForFiftyProducts`, `filtersTheList`, `sortsByEachAllowedField` | La pantalla Stock: buscar, filtrar y ordenar |
| 4. Un solo formato de error, con errores por campo | [ApiExceptionHandler](backend/src/main/java/com/stockempresas/shared/ApiExceptionHandler.java) | [ApiExceptionHandlerTest](backend/src/test/java/com/stockempresas/shared/ApiExceptionHandlerTest.java): `reportsEveryWrongFieldWithoutLoggingTheValues` | Guardar un producto sin nombre |
| 5. Autenticación con roles y una acción que un rol no puede hacer (403) | [StockService](backend/src/main/java/com/stockempresas/product/StockService.java), corregir stock: `@PreAuthorize("hasRole('SUPERVISOR')")` | [StockCorrectionTest](backend/src/test/java/com/stockempresas/product/StockCorrectionTest.java): `doesNotLetAnOperatorCorrect` | El operador no puede corregir stock; el supervisor sí |
| 6. Esquema con migraciones versionadas | [db/migration](backend/src/main/resources/db/migration) (Flyway) | [AccountsMigrationTest](backend/src/test/java/com/stockempresas/AccountsMigrationTest.java): `migrationCreatesAccountTablesOnAnEmptyDatabase` | Se aplican solas al levantar |
| 7. Pruebas de integración contra el mismo motor | [TestcontainersConfiguration](backend/src/test/java/com/stockempresas/TestcontainersConfiguration.java): `postgres:18-alpine`, la misma imagen que Compose | Las pruebas con base de datos la usan | `./mvnw verify` |
| 8. Un solo comando, con datos y usuarios de ejemplo | [compose.yaml](compose.yaml) y [db/demo](backend/src/main/resources/db/demo) | [DemoDataTest](backend/src/test/java/com/stockempresas/DemoDataTest.java): `loadsThreeCompaniesAndOneUserPerRole`, `everyUserHasTheDocumentedPassword` | `docker compose up --build` |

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

## Uso de IA

**Herramientas:**

- **Claude Code** con los modelos Claude Opus 5.6 y Sonnet 5.6: investigar, planificar, escribir código, pruebas y documentación, y revisar cada cambio en sesiones separadas de la que lo escribió.
- **Orca**, para tener varios agentes en paralelo, cada uno en su rama.
- **Figma**, con ayuda de la IA, para los bocetos de las pantallas.

**Cómo se trabajó:** la IA investigó, propuso y escribió. Yo decidí el alcance, la arquitectura y los patrones, aprobé cada plan antes de programar y cada merge antes de integrarlo.

**Un ejemplo de algo que corregí.** Para reconocer el producto al recibir un envío, la IA propuso reemplazar la cadena de responsabilidad (Chain of Responsibility) por un solo método, porque quedaban dos pasos y es más fácil de explicar. Mantuve la cadena: quiero poder sumar criterios sin tocar los que ya existen. Se ve en [ProductMatcher](backend/src/main/java/com/stockempresas/product/ProductMatcher.java): cada paso es una clase, y el orden se escribe en un solo lugar.
