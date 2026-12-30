# Manual de usuario

Este manual explica cómo usar **Pedidos y stock** paso a paso. No hace falta saber de programación.

- [1. Para qué sirve](#1-para-qué-sirve)
- [2. Cómo entrar](#2-cómo-entrar)
- [3. Un pedido completo](#3-un-pedido-completo)
- [4. Cuando llega distinto](#4-cuando-llega-distinto)
- [5. Productos, precios y catálogo](#5-productos-precios-y-catálogo)
- [6. Cambiar, pausar o cancelar un pedido](#6-cambiar-pausar-o-cancelar-un-pedido)
- [7. Empleados, red y novedades](#7-empleados-red-y-novedades)
- [8. Errores comunes y qué hacer](#8-errores-comunes-y-qué-hacer)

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

El rol define qué puede hacer cada persona:

- **Operador:** productos, stock, pedidos y envíos.
- **Supervisor:** lo mismo, y además corregir el stock.
- **Administrador:** todo lo anterior, y además invitar empleados, cambiar roles y manejar la red.

En una instalación de prueba, los mails no salen a internet. Se leen en <http://127.0.0.1:8025>.

### Registrar una empresa nueva

1. En la pantalla de ingreso, elegir **Registrar mi empresa**.
2. Completar los datos de la empresa (nombre, CUIT y a qué se dedica) y los de su cuenta. La contraseña tiene que tener 12 caracteres o más.
3. Elegir **Crear mi cuenta**.

![Formulario para registrar una empresa y la cuenta de su administrador](docs/manual/42-registrar-empresa.png)

4. Llega un código de 6 números al mail. Escribirlo y elegir **Confirmar**. El código vence en 5 minutos y sirve una sola vez.

![Pantalla que pide el código de 6 números que llegó por mail](docs/manual/43-codigo-por-mail.png)

Las personas que activan la **doble verificación** (en **Mi cuenta**, abajo a la izquierda, sobre su nombre) reciben un código como este cada vez que ingresan.

Para salir, usar el botón **Salir**, abajo a la izquierda.

## 3. Un pedido completo

### Pedro hace el pedido

Al entrar, **Inicio** muestra lo que hay para hacer y lo que está esperando a otra empresa.

![Inicio de Pedro: hay un envío para contar y un pedido mandado que espera respuesta](docs/manual/03-inicio-comprador.png)

1. Elegir **Hacer un pedido** y después la empresa proveedora.
2. Escribir la cantidad al lado de cada producto. Abajo aparece el total.

![Catálogo de la Distribuidora con 12 aguas y 6 jugos, total 21.600 pesos](docs/manual/04-elegir-productos.png)

3. Elegir **Revisar pedido**.

![Resumen del pedido antes de mandarlo, con subtotales y total](docs/manual/05-revisar-pedido.png)

4. Elegir **Mandar pedido**. Los precios quedan fijos.

![Pedido mandado, con la línea de tiempo de lo que pasó](docs/manual/06-pedido-mandado.png)

### Carla acepta y despacha

1. En **Inicio**, elegir **Responder** en el pedido de Pedro.

![Inicio de Carla con un pedido para responder](docs/manual/07-inicio-vendedor.png)

2. Revisar las cantidades. Si alcanza para todo, elegir **Aceptar pedido**. También se puede **Rechazar**, y en ese caso hay que escribir el motivo.

![Pedido para responder, con lo disponible y lo que piden de cada producto](docs/manual/08-responder-pedido.png)

3. La mercadería queda reservada. Cuando esté lista, elegir **Despachar**.

![Pedido aceptado, listo para despachar, con lo que sale y lo que queda en stock](docs/manual/09-pedido-aceptado.png)

4. Confirmar con **Despachar**. Un pedido despachado no se puede cancelar.

![Ventana que pide confirmar el despacho de 18 unidades](docs/manual/10-despachar.png)

El envío queda **En camino**. Con **Ver remito** se abre el remito del envío.

![Envío en camino después del despacho](docs/manual/11-envio-en-camino.png)

### Pedro cuenta y recibe

1. En **Inicio**, elegir **Contar** en el envío.
2. Escribir cuántas unidades llegaron de cada producto. No se muestra cuántas mandaron, para que se cuente de verdad.

![Pantalla para contar lo que llegó, con las cantidades escritas](docs/manual/13-contar.png)

3. Elegir **Revisar lo contado**. Si coincide, elegir **Recibir y sumar**.

![Ventana que pide confirmar que se suman las unidades al stock](docs/manual/14-recibir-y-sumar.png)

El stock de Pedro ya está actualizado. Si un producto no estaba en su lista, se agrega solo.

![Envío recibido: las cantidades coinciden y se sumaron al stock](docs/manual/15-envio-recibido.png)

Si no corresponde recibir nada, desde el envío se puede elegir **Rechazar todo** y escribir el motivo. La mercadería vuelve al stock de quien la mandó.

Quien vende también puede mandar mercadería sin que se la pidan, con **Envío sin pedido** en **Inicio**.

## 4. Cuando llega distinto

Ejemplo: mandaron 10 aguas y llegaron 8.

1. Pedro cuenta, escribe **8** y elige **Revisar lo contado**.
2. En **¿Qué pasó?** elige **No llegaron** o **Dañados**.

![Pantalla de diferencia: mandaron 10, contó 8 y faltan 2](docs/manual/16-diferencia.png)

3. Elige **Avisar la diferencia** y confirma. Su stock no cambia hasta que la otra empresa responda.

![Envío con diferencias, avisado y a la espera de respuesta](docs/manual/17-diferencia-avisada.png)

4. Carla entra, y en **Inicio** elige **Revisar**.

![Carla ve lo que contó el comprador y cuántas unidades faltan](docs/manual/18-revisar-diferencia.png)

5. Carla tiene dos caminos:
   - **Aceptar la diferencia:** a Pedro se le suman las 8 y a Carla le vuelven las 2.
   - **No acepto:** escribe el motivo y Pedro tiene que contar de nuevo. Mientras tanto no cambia ningún stock.

![Envío recibido después de que Carla aceptó la diferencia](docs/manual/19-diferencia-aceptada.png)

Si las 2 unidades en realidad se perdieron, un supervisor lo corrige después en **Stock**.
