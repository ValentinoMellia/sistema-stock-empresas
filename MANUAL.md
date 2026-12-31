# Manual de usuario

Este manual explica cómo usar **Pedidos y stock** paso a paso. No hace falta saber de programación.

- [1. Para qué sirve](#1-para-qué-sirve)
- [2. Cómo entrar](#2-cómo-entrar)
- [3. Un pedido completo](#3-un-pedido-completo)
- [4. Cuando llega distinto](#4-cuando-llega-distinto)
- [5. Productos, precios y catálogo](#5-productos-precios-y-catálogo)
- [6. Cambiar, pausar o cancelar un pedido](#6-cambiar-pausar-o-cancelar-un-pedido)
- [7. Empleados, empresa, red, novedades y actividad](#7-empleados-empresa-red-novedades-y-actividad)
- [8. Administración de la plataforma](#8-administración-de-la-plataforma)
- [9. Errores comunes y qué hacer](#9-errores-comunes-y-qué-hacer)

## 1. Para qué sirve

Es un sistema para que una empresa le pida mercadería a otra y las dos vean lo mismo:

- Quien compra elige productos del catálogo de su proveedor, con el precio del día.
- Quien vende acepta, y la mercadería queda reservada.
- Cuando la mercadería sale, se descuenta del stock de quien vende.
- Quien compra cuenta lo que llegó, y recién entonces se suma a su stock.

En los ejemplos, **Pedro** (Kiosco La Esquina) compra y **Carla** (Distribuidora del Centro) vende.

## 2. Cómo entrar

Abrir en el navegador la dirección del sistema. En una instalación de prueba es <http://localhost:8081>. Para levantarla, ver el [README](README.md).

![Página de inicio del sistema, con los botones Ingresar y Registrar mi empresa](docs/manual/01-inicio-publico.png)

Elegir **Ingresar**, escribir el mail y la contraseña, y confirmar con **Ingresar**.

![Pantalla para ingresar, con los campos Mail y Contraseña completos](docs/manual/02-ingresar.png)

### Cuentas de prueba

La contraseña de todas es `demo-password-2026`.

| Persona | Empresa | Rol | Mail |
|---|---|---|---|
| Pedro Prueba | Kiosco La Esquina | Administrador | `admin@kiosco.example` |
| Carla Muestra | Distribuidora del Centro | Operador | `operador@distribuidora.example` |
| Martín Ficticio | Distribuidora del Centro | Supervisor | `supervisor@distribuidora.example` |
| Lucía Ejemplo | Distribuidora del Centro | Administrador | `admin@distribuidora.example` |
| Rosa Inventada | Almacén Don Pepe | Administrador | `admin@almacen.example` |
| Dora Demo | Distribuidora del Centro | Operador, con doble verificación | `codigo@distribuidora.example` |
| Administración de la plataforma | (ninguna) | Administrador de la plataforma | `admin@plataforma.example` |

El rol define qué puede hacer cada persona:

- **Operador:** productos, stock, pedidos y envíos.
- **Supervisor:** lo mismo, y además corregir el stock y ver la actividad del equipo.
- **Administrador:** todo lo anterior, y además invitar empleados, cambiar roles, manejar la red y el tipo de empresa.
- **Administrador de la plataforma:** no pertenece a ninguna empresa. Ve las empresas registradas y puede suspenderlas.

En una instalación de prueba, los mails no salen a internet. Se leen en <http://127.0.0.1:8025>.

### Olvidé mi contraseña

1. En la pantalla de ingreso, elegir **Olvidé mi contraseña**.
2. Escribir el mail y elegir **Mandarme un código**.

![Pantalla para pedir el código, con el mail escrito](docs/manual/44-olvide-contrasena.png)

3. Escribir el código de 6 números que llegó y la contraseña nueva, de 12 caracteres o más. Elegir **Cambiar mi contraseña**. El código vence en 5 minutos y sirve una sola vez; si no llegó, elegir **Pedir otro código**.

![Pantalla con el código y la contraseña nueva](docs/manual/45-contrasena-nueva.png)

Aparece **Ya cambiaste tu contraseña. Ingresá con la nueva.** Por seguridad, la pantalla no dice si ese mail tiene una cuenta.

### Registrar una empresa nueva

1. En la pantalla de ingreso, elegir **Registrar mi empresa**.
2. Completar los datos de la empresa (nombre, CUIT y a qué se dedica) y los de su cuenta. La contraseña tiene que tener 12 caracteres o más.
3. Elegir **Crear mi cuenta**.

![Formulario para registrar una empresa y la cuenta de su administrador](docs/manual/42-registrar-empresa.png)

4. Llega un código de 6 números al mail. Escribirlo y elegir **Confirmar**. El código vence en 5 minutos y sirve una sola vez.

![Pantalla que pide el código de 6 números que llegó por mail](docs/manual/43-codigo-por-mail.png)

Las personas que activan la **doble verificación** (tocando el nombre propio, abajo a la izquierda, se abre **Mi cuenta**) reciben un código como este cada vez que ingresan.

Para salir, usar el botón **Salir**, abajo a la izquierda.

## 3. Un pedido completo

### Pedro hace el pedido

Al entrar, **Tareas** muestra lo que hay para hacer y lo que está esperando a otra empresa.

En algunas capturas, esta sección del menú todavía figura como «Inicio».

![Tareas de Pedro: hay dos envíos para contar, un pedido en espera para corregir y otro mandado que espera respuesta](docs/manual/03-inicio-comprador.png)

1. Elegir **Hacer un pedido** y después la empresa proveedora.
2. Escribir la cantidad al lado de cada producto. Abajo aparece el total.

![Catálogo de la Distribuidora con 12 aguas y 6 jugos, total 21.600 pesos](docs/manual/04-elegir-productos.png)

3. Elegir **Revisar pedido**.

![Resumen del pedido antes de mandarlo, con subtotales y total](docs/manual/05-revisar-pedido.png)

4. Elegir **Mandar pedido**. Los precios quedan fijos.

![Pedido mandado, con la línea de tiempo de lo que pasó](docs/manual/06-pedido-mandado.png)

### Carla acepta y despacha

1. En **Tareas**, elegir **Responder** en el pedido que mandó Pedro. El número está en la columna **Cuál**.

![Tareas de Carla: un pedido para responder, uno para despachar y una diferencia para revisar](docs/manual/07-inicio-vendedor.png)

2. Revisar las cantidades. Si alcanza para todo, elegir **Aceptar pedido**. También se puede **Rechazar**, y en ese caso hay que escribir el motivo.

![Pedido para responder, con lo disponible y lo que piden de cada producto](docs/manual/08-responder-pedido.png)

3. La mercadería queda reservada. Cuando esté lista, elegir **Despachar**.

![Pedido aceptado, listo para despachar, con lo que sale y lo que queda en stock](docs/manual/09-pedido-aceptado.png)

4. Confirmar con **Despachar**. Un pedido despachado no se puede cancelar.

![Ventana que pide confirmar el despacho de 18 unidades](docs/manual/10-despachar.png)

El envío queda **En camino**. Con **Ver remito** se abre el remito del envío. Quien recibe ve ahí las cantidades recién después de contar lo que llegó.

![Envío en camino después del despacho](docs/manual/11-envio-en-camino.png)

### Pedro cuenta y recibe

1. En **Tareas**, elegir **Contar** en el envío que despachó Carla. El número está en la columna **Cuál**.
2. Escribir cuántas unidades llegaron de cada producto. No se muestra cuántas mandaron, para que se cuente de verdad.

![Pantalla para contar lo que llegó, con las cantidades escritas](docs/manual/13-contar.png)

3. Elegir **Revisar lo contado**. Si coincide, elegir **Recibir y sumar**.

![Ventana que pide confirmar que se suman las unidades al stock](docs/manual/14-recibir-y-sumar.png)

El stock de Pedro ya está actualizado. Si un producto no estaba en su lista, se agrega solo.

![Envío recibido: las cantidades coinciden y se sumaron al stock](docs/manual/15-envio-recibido.png)

Si no corresponde recibir nada, entrar en **Envíos**, abrir el envío, elegir **Rechazar todo**, escribir el motivo y confirmar con **Rechazar el envío**. La mercadería vuelve al stock de quien la mandó.

Quien vende también puede mandar mercadería sin que se la pidan, con **Envío sin pedido** en **Tareas**.

## 4. Cuando llega distinto

Ejemplo: mandaron 10 aguas y llegaron 8.

1. Pedro cuenta, escribe **8** y elige **Revisar lo contado**.
2. En **¿Qué pasó?** elige **No llegaron** o **Dañados**.

![Pantalla de diferencia: mandaron 10, contó 8 y faltan 2](docs/manual/16-diferencia.png)

3. Elige **Avisar la diferencia** y confirma. Su stock no cambia hasta que la otra empresa responda.

![Envío con diferencias, avisado y a la espera de respuesta](docs/manual/17-diferencia-avisada.png)

4. Carla entra, y en **Tareas** elige **Revisar**.

![Carla ve lo que contó el comprador y cuántas unidades faltan](docs/manual/18-revisar-diferencia.png)

5. Carla tiene dos caminos:
   - **Aceptar la diferencia** y confirmar: a Pedro se le suman las 8 y a Carla le vuelven las 2.
   - **No acepto:** escribe el motivo y elige **Pedir otro conteo**. Pedro tiene que contar de nuevo. Mientras tanto no cambia ningún stock.

![Envío recibido después de que Carla aceptó la diferencia](docs/manual/19-diferencia-aceptada.png)

Si las 2 unidades en realidad se perdieron, un supervisor lo corrige después en **Stock**.

## 5. Productos, precios y catálogo

Los ejemplos usan la cuenta de Carla. El catálogo es para empresas que le venden a otras: si no aparece **Publicar**, un administrador lo activa en **Mi cuenta**, con **Le vendo a otras empresas**.

### Cargar un producto

1. Entrar en **Stock**. Se puede buscar, filtrar y ordenar la lista.

![Lista de productos con precio, stock, reservado y disponible](docs/manual/20-stock.png)

**Disponible** es el stock menos lo reservado para pedidos aceptados.

2. Elegir **Agregar producto** y completar el código propio, el nombre, el código de barras y, si se quiere, el stock inicial y el precio.

![Formulario de un producto nuevo completo](docs/manual/21-producto-nuevo.png)

3. Elegir **Guardar producto**. Para ver o cambiar el producto, tocar su nombre en la lista.

![Ficha del producto, con sus movimientos de stock](docs/manual/22-producto.png)

En la ficha, **Registrar entrada** suma mercadería que llegó por fuera del sistema y **Registrar salida** descuenta una venta. **Corregir stock** solo lo ve un supervisor o un administrador.

### Poner precio y publicar

Un producto se ofrece a otras empresas solo si tiene precio y está publicado.

1. En la ficha, elegir **Publicar**. Si no tiene precio, se pide primero.
2. Escribir el precio y elegir **Guardar precio**.

![Ventana para poner el precio de un producto](docs/manual/23-poner-precio.png)

3. Elegir **Publicar** y confirmar.

![Ventana que pide confirmar la publicación del producto](docs/manual/24-publicar.png)

El producto aparece en el catálogo. Las otras empresas ven el precio, pero no el stock.

![Producto publicado, con el aviso de que ya está en el catálogo](docs/manual/25-producto-publicado.png)

Para sacarlo del catálogo, elegir **Dejar de ofrecer**.

## 6. Cambiar, pausar o cancelar un pedido

### Modificar (quien compra)

Mientras nadie respondió, Pedro puede entrar al pedido y elegir **Modificar pedido**.

![Pedido mandado, con los botones Cancelar pedido y Modificar pedido](docs/manual/26-pedido-mandado-acciones.png)

Cambia las cantidades, elige **Revisar pedido** y lo manda de nuevo.

![Catálogo con las cantidades del pedido ya escritas, para cambiarlas](docs/manual/27-modificar.png)

### Aceptar con menos (quien vende)

1. Al responder, Carla escribe cuántas puede mandar de cada producto y elige **Aceptar con menos**.

![Respuesta a un pedido: piden 200 jugos, hay 120 disponibles y se van a mandar 100](docs/manual/28-aceptar-con-menos.png)

2. El pedido queda **esperando que confirmen**.

![Cambio mandado, con lo pedido y lo que se va a mandar](docs/manual/29-cambio-mandado.png)

3. Pedro entra al pedido, mira las cantidades nuevas y elige **Confirmar el cambio** y lo confirma en la ventana, o cancela el pedido.

![Pedro ve que le mandan menos y puede confirmar el cambio](docs/manual/30-confirmar-cambio.png)

### Pausar (quien vende)

Después de aceptar un pedido y antes de despacharlo, Carla puede elegir **Pausar pedido** y, si quiere, escribir el motivo. La reserva se libera.

![Ventana para pausar un pedido, con el motivo escrito](docs/manual/31-pausar.png)

Pedro ve el motivo, elige **Corregir y mandar**, revisa y lo manda de nuevo. Carla tiene que volver a aceptarlo.

![Pedido en espera, con el motivo y el botón Corregir y mandar](docs/manual/32-pedido-pausado.png)

### Cancelar

Cualquiera de las dos empresas puede cancelar mientras el pedido no haya salido: **Cancelar pedido**, escribir el motivo y confirmar.

![Ventana para cancelar un pedido, con el motivo escrito](docs/manual/33-cancelar.png)

![Pedido cancelado](docs/manual/34-pedido-cancelado.png)

## 7. Empleados, empresa, red, novedades y actividad

### Invitar a un empleado (administrador)

1. Entrar en **Mi empresa** y elegir **Invitar empleado**.

![Lista de empleados de la empresa](docs/manual/35-mi-empresa.png)

2. Escribir el mail, elegir el rol y elegir **Mandar invitación**.

![Ventana para invitar a un empleado, con el mail y el rol](docs/manual/36-invitar-empleado.png)

3. La persona recibe un enlace que vence en 48 horas y sirve una sola vez. Al abrirlo, escribe su nombre, su teléfono y una contraseña, y elige **Crear mi cuenta**.

![Pantalla para aceptar la invitación y crear la cuenta](docs/manual/37-aceptar-invitacion.png)

En la misma lista, **Cambiar** permite cambiar el rol de una persona o desactivarla.

### Tipo de empresa y a quién le vende (administrador)

Tocar el nombre propio, abajo a la izquierda. Se abre **Mi cuenta**; el bloque es **Tu empresa**:

- **Tipo:** Fábrica, Distribuidor, Subdistribuidor o Comercio.
- **Le vendo a otras empresas:** marcarlo para que la empresa pueda ofrecer un catálogo.
- **Llevo la mercadería:** marcarlo si la empresa hace el reparto.

Elegir **Guardar cambios**. Aparece **Guardamos los cambios.**

![Mi cuenta, con el tipo de empresa y la opción de venderle a otras](docs/manual/46-tipo-de-empresa.png)

Si hay pedidos sin terminar, el sistema no deja dejar de vender. Primero hay que cerrarlos.

### La red de un proveedor

La red sirve para avisar cambios de precio y de catálogo a los clientes. Nadie ve el stock.

1. El administrador de quien vende entra en **Mi empresa**, pestaña **Mi red**. La primera vez, escribe el nombre de la red y elige **Crear mi red**.
2. Elegir **Invitar a la red**, escribir el CUIT de la empresa y mandar la invitación.

![Red de la Distribuidora del Sur, con una empresa invitada](docs/manual/39-red-invitada.png)

3. El administrador de la otra empresa la ve en **Novedades** y elige **Aceptar** o **Rechazar**.

![Novedades de un comercio, con dos invitaciones a redes y cambios de precio](docs/manual/40-invitacion-a-la-red.png)

Puede pedirle mercadería a la proveedora aunque no esté en su red.

### Novedades

En **Novedades** aparecen los cambios de las redes en las que está la empresa: productos nuevos y precios, con el valor de antes y el de ahora. **Marcar como vistas** quita la marca de **Nueva**.

![Lista de novedades con un cambio de precio de 850 a 900 pesos](docs/manual/41-novedades.png)

### Actividad del equipo (supervisor y administrador)

En **Actividad** se ve quién hizo qué: envíos, pedidos, movimientos de stock y cambios de precio. **Ver** abre lo que se hizo.

- Se puede filtrar por **Persona**, **Desde**, **Hasta** y **Tipo**.
- Muestra los últimos 7 días. Se pueden elegir como mucho 90 días.
- Los totales de arriba también filtran: tocar uno muestra solo ese tipo.

![Actividad del equipo, con los filtros, los totales y la lista](docs/manual/47-actividad.png)

## 8. Administración de la plataforma

Es para el administrador de la plataforma. Al entrar ve **Empresas registradas**.

1. Buscar por nombre o CUIT, o filtrar por **Estado**: Todas, Activas o Suspendidas.

![Lista de empresas registradas, con su CUIT, tipo y estado](docs/manual/48-plataforma.png)

2. Para suspender una empresa, elegir **Suspender**, escribir el motivo y confirmar. Sus usuarios no pueden entrar, nadie puede pedirle ni mandarle, y lo que está en curso queda en pausa.

![Ventana para suspender una empresa, con el motivo escrito](docs/manual/49-suspender.png)

![Empresa suspendida, con su motivo y el botón Reactivar](docs/manual/50-suspendida.png)

3. Para devolverle el acceso, elegir **Reactivar** y confirmar. Sus usuarios vuelven a entrar y lo que estaba en pausa sigue.

## 9. Errores comunes y qué hacer

El texto en negrita es el que muestra la pantalla.

### Al ingresar o registrarse

| Lo que dice | Qué hacer |
|---|---|
| **El mail o la contraseña no coinciden.** | Revisar los dos datos y probar otra vez. |
| **Podés volver a ingresar en 1 minuto.** | Hubo varios intentos seguidos. Esperar el tiempo que indica. |
| **Tu sesión venció. Volvé a ingresar.** | Escribir de nuevo el mail y la contraseña. |
| **El código no coincide o venció. Pedí otro.** | Elegir **Pedir otro código** y usar el último que llegó. |
| **Ya hay una empresa registrada con ese CUIT.** | Revisar el CUIT. Si la empresa ya está, pedirle una invitación a su administrador. |
| **Tiene que tener 12 caracteres o más.** | Elegir una contraseña más larga. |
| **Este enlace ya no sirve.** | La invitación venció o ya se usó. Pedir otra al administrador. |
| **Tu empresa está suspendida.** | No se puede entrar hasta que el administrador de la plataforma la reactive. |

![Mensaje de mail o contraseña que no coinciden](docs/manual/error-mail-o-contrasena.png)

![Mensaje de empresa suspendida al ingresar](docs/manual/error-empresa-suspendida.png)

### Con los productos

| Lo que dice | Qué hacer |
|---|---|
| **Ya tenés un producto con ese código.** | Usar otro código, o buscar el producto que ya existe en **Stock**. |
| **Solo hay 0 unidades para vender.** (al registrar una salida) | Escribir una cantidad menor. Si el stock está mal, pedir que un supervisor lo corrija. |

![Aviso de código de producto repetido](docs/manual/error-codigo-repetido.png)

### Con los pedidos

| Lo que dice | Qué hacer |
|---|---|
| **Escribí la cantidad de al menos un producto.** | Poner una cantidad antes de revisar el pedido. |
| **«Agua mineral 500 ml» ahora sale $ 900. Revisá el total antes de mandar.** | El precio cambió mientras se armaba el pedido. Mirar el total nuevo y, si sirve, mandarlo. |
| **Solo hay 120 unidades.** | No alcanza lo disponible. Escribir una cantidad menor. |
| **Si no podés mandar nada, rechazá el pedido.** | Elegir **Rechazar** y escribir el motivo. |
| **Escribí el motivo.** | Completar el motivo para rechazar o cancelar. |
| **Otra persona lo modificó. Mirá cómo quedó.** | Alguien cambió o canceló lo que estaba en pantalla. Revisar cómo quedó antes de seguir. |

![Aviso de que el precio cambió mientras se armaba el pedido](docs/manual/error-cambio-precio.png)

![Aviso de que otra persona modificó el pedido](docs/manual/error-otro-lo-cambio.png)

### Con la empresa y la actividad

| Lo que dice | Qué hacer |
|---|---|
| **Hay pedidos sin terminar. Cerralos antes de hacer este cambio.** | Terminar o cancelar los pedidos abiertos y volver a guardar. |
| **Elegí como mucho 90 días.** | Acercar las fechas **Desde** y **Hasta**. |
| **«Desde» tiene que ser anterior a «Hasta».** | Corregir el orden de las fechas. |

![Aviso de pedidos sin terminar al cambiar la empresa](docs/manual/error-pedidos-sin-terminar.png)

![Aviso de que las fechas pasan los 90 días](docs/manual/error-actividad-90.png)

### Cualquier otro caso

Si aparece **No pudimos completar la operación. Probá de nuevo.**, actualizar la página, mirar si el cambio se guardó y, si no, repetirlo.
