# MAOZ 3.6: launcher para Chevrolet Sail 1.4

MAOZ es una **versión modificada de [StradaOS](https://github.com/lordnordic-debug/StradaOS)** (de lordnordic-debug),
basada en la versión 2.47.1, bajo la licencia **GNU GPL v3.0** (ver `LICENSE`). El código fuente completo está en esta carpeta.
No está afiliado a StradaOS, Google, Apple ni Chevrolet.

| Oscuro | Claro |
|---|---|
| ![Inicio oscuro](capturas/inicio_oscuro.png) | ![Inicio claro](capturas/inicio_claro.png) |

Mapa sin conexión (Guayaquil centro): ![Mapa](capturas/mapa_guayaquil.png)

## Qué trae
- **Liquid Glass morado**: un tema de vidrio translúcido propio, con el acento morado por defecto. Puedes elegir **oscuro o claro**
  en Ajustes → Apariencia (Modo) y apagar el vidrio con el interruptor "Liquid Glass". Los temas de pago de StradaOS no vienen incluidos.
- **Mapa dentro de la APK**: OpenStreetMap de Guayas, Santa Elena y Manabí (Guayaquil, Manta, Puerto Viejo, Montecristi, Portoviejo…),
  unos 35 MB. Se copia la primera vez que abres MAOZ y funciona **sin internet**. Si quieres todo Ecuador (130 MB),
  descárgalo una vez desde Ajustes → Mapa.
- En el centro, el mapa siempre activo con el botón **Android Auto** (desde la 3.3 ya no sale CarPlay; si algún día lo quieres:
  Ajustes → Mapa y clima → Botones de conexión) y, al lado, la **recomendación del momento** («¿Vamos a…?»).
  La navegación integrada guía sin cerrar el mapa y la música sigue sonando.
- Tarjeta del carro: foto de tu Sail con sombra debajo y el nombre **"Chevrolet Sail 1.4"**, sin año. Velocímetro en km/h y, al lado, los **kilómetros de hoy** que se actualizan con el GPS. Sin clima ni temperatura.
- Barra inferior: **Bluetooth, Cámara, Navegador, Archivos, Spotify, Jarvis, Sonido, Ajustes y Apps** (sin Radio).
  La cámara de reversa del sistema no se toca: sigue saliendo sola al poner reversa.
- **Carátulas de Spotify** por Bluetooth (cada carátula se baja una sola vez) y audio Bluetooth como parlante.
- **No se actualiza solo** y no busca actualizaciones: las versiones nuevas te las paso yo.

## Novedades 3.6: esquinas, todos los puntos de Guayaquil y voz como Waze

- **Buscar por esquina**: «José Mascote y Huancavilca», «Tungurahua y la A», «Av. Quito & Padre Solano»,
  «Huancavilca entre José Mascote y Tulcán». Sale primero la esquina, con el barrio («Esquina · cerca de Sucre»).
  Entiende «y», «e», «esquina», «con», «&», «/» y «entre … y …»; «la A» = Calle A; «Garaycoa» = «Garaicoa»,
  «primero» = «1». Son 51 mil esquinas de 6.951 calles de Guayaquil, Durán y Samborondón (Overture Maps).
- **26 mil lugares más** (98 mil en total): los puntos de OpenStreetMap que trae el mapa (farmacias, gasolineras,
  colegios, iglesias, paradas de la Metrovía…), barrios y ciudadelas, paradas y terminales, colegios, parques y
  edificios con nombre (Overture). Íconos nuevos: parada de bus, colegio, iglesia y parque.
- **Ya no salen resultados en la India**: la búsqueda por internet (solo si no hay nada sin internet) queda
  limitada a Ecuador.
- **La voz de MAOZ, como Waze**: frases grabadas en español (voz Piper «es_MX claude», Apache 2.0) que se juntan
  al hablar: «En 500 metros, gira a la derecha» → «En 200 metros…» → «Gira a la derecha. Luego, gira a la
  izquierda». Habla sin internet y aunque la radio no tenga ningún motor de voz. El primer aviso depende de la
  velocidad (2 km en la Perimetral, 1 km en avenidas rápidas, 500 m en la ciudad); redondeles («toma la segunda
  salida del redondel»), llegada («tu destino está a la derecha»), radar, recálculo y pasos elevados. No repite
  «continúa recto» cuando solo cambia el nombre de la calle. Ajustes → Mapa y clima → «Voz de MAOZ (como Waze)» y
  «Probar la voz». Muestra: `capturas/voz_maoz_muestra.m4a`. Apagada, habla la voz del sistema (que también dice el
  nombre de las calles, si la radio tiene un motor de voz en español).
- **MAOZ GPS 2.2 (celular)**: si el celular solo da «ubicación aproximada» o tiene la ubicación apagada, lo dice en
  palabras simples y igual manda la aproximada. Explica que «Conectado para llamadas y audio» es normal: el GPS va
  por un canal de datos aparte que Android no muestra en esa lista (no hace falta compartir internet).

Herramientas (en `tools/`): `mapa_pois.py` (puntos del .map), `extras_bajar.py` y `calles_bajar.py` (Overture),
`lugares_extra.py` + `lugares_db.py --osm --ovt --calles` (la base), `voz_clips.py` (la voz).

## Novedades 3.5: todos los lugares, pasos elevados como en Waze y mapa tipo Google
### Todos los lugares, sin internet
- **71.547 lugares de Guayas y Manabí** dentro de la APK: consultorios, clínicas, torres médicas, farmacias, gasolineras,
  restaurantes, bancos, tiendas… (datos de **Overture Maps**, gratis). Antes solo salían los pocos que tiene OpenStreetMap.
- Salen las **torres médicas y edificios** que aparecen en las direcciones: «Omni Hospital Torre 1», «Torre Médica Xima»,
  «Clínica Kennedy Alborada, Torre Sur», «Edificio Ágora Medical Center»… con cuántos consultorios hay adentro.
- Busca por **nombre o dirección**: «primax juan tanca» → la Primax de la Av. Juan Tanca Marengo; «uraga» o
  «centro dermatológico uraga» → Clínica Úraga. Las palabras como «centro», «clínica» o «dr.» pesan menos.
- **La lista sale mientras escribes**, debajo del buscador, a todo el ancho y con **hasta 36 sugerencias** (antes 6).
  Primero lo que se llama como lo que escribes, luego calles y barrios del mapa, luego el resto, del más cerca al más lejos.
  Si el teclado de la radio tapa toda la pantalla, las primeras sugerencias salen en la barra del teclado.
- Las categorías (Farmacias, Hospitales, Gasolina, Comida, Parqueo, Café) también usan los 71 mil lugares.
- Buscar tarda milisegundos. La primera vez que abres la 3.5, la radio copia la base (19 MB) en segundo plano.

![Buscar «omni torre 1»](capturas/buscar_omni_torre1.png)
![Buscar «centro dermatológico uraga»](capturas/buscar_uraga.png)

### Pasos elevados, como en Waze
Con una ruta activa, MAOZ revisa los puentes y pasos a desnivel del mapa a lo largo de la ruta y avisa con voz y un letrero:
- **«Sube al paso elevado»** cuando la ruta sigue por encima (y abajo hay otra vía que te sacaría de la ruta).
- **«No subas al paso elevado: sigue por la derecha (o izquierda)»** cuando tienes que quedarte abajo, por ejemplo para girar en el cruce.
- Avisa a unos 300 m y otra vez al llegar a la rampa. Los puentes sobre ríos (sin vía al lado) no avisan nada.
- Se apaga en Ajustes → Avisos de MAOZ → «Pasos elevados en la ruta».

![Sube al paso elevado](capturas/guia_paso_elevado.png)

### Mapa como Google Maps
- Colores nuevos: fondo casi blanco, parques verdes, agua celeste y avenidas grandes en amarillo; de noche, el azul pizarra de Google.
- Al acercar (zoom 16+) salen los **puntos de colores** de los lugares: rojo salud, verde farmacia, naranja comida,
  amarillo gasolina, azul tiendas; y desde zoom 17, sus nombres.

| Día | Noche |
|---|---|
| ![Mapa de día](capturas/mapa_google_claro.png) | ![Mapa de noche](capturas/mapa_google_oscuro.png) |

### Velocidad del celular y MAOZ GPS 2.1
- El velocímetro de la tarjeta del carro ya usa la velocidad del celular cuando llega por Bluetooth (dice **«GPS celular»**).
  Necesita que el celular tenga señal GPS: al aire libre, con el carro andando.
- **MAOZ GPS 2.1** (celular): mientras el GPS todavía no fija (adentro, en el parqueadero), manda la **ubicación aproximada**
  del propio celular para que el mapa ya esté en su sitio; esa no toca el velocímetro ni la guía. El reloj del celular ya no
  afecta (antes, con la hora mal puesta, podía quedarse en «buscando señal GPS»).
- Las dos apps se entienden con las versiones anteriores, pero conviene actualizar ambas.

Datos de lugares: © Overture Maps Foundation, licencia CDLA Permissive 2.0. Para rehacer la base: `tools/lugares_bajar.py` y `tools/lugares_db.py`.

## Novedades 3.4: GPS del celular que sí se conecta
### Qué fallaba
En 3.2/3.3 la radio abría el canal del GPS **una sola vez**, al mostrar el inicio. Si el Bluetooth de la radio arrancaba
después (pasa al encender el carro) o se reiniciaba, MAOZ dejaba de escuchar para siempre y el celular decía
«Sin conexión con la pantalla · reintentando».

### Qué cambió en la radio (MAOZ 3.4)
- Un vigilante revisa cada 2 s: si el Bluetooth de la radio está apagado lo enciende (una vez), y si el canal se cae lo vuelve a abrir.
- Escucha de tres formas: **con seguridad**, **sin seguridad** y por un **canal fijo** (para radios que no anuncian el servicio).
- Si el celular no logra llegar, **la radio llama al celular** cada 20 s (al último que se conectó y a los Android emparejados; nunca al iPhone).
- Al conectar saluda al celular, así la app sabe que llegó a MAOZ y no a otra cosa.
- Si el celular se reconecta, gana la conexión nueva; si deja de mandar datos 20 s, se corta y se reintenta.
- En la velocidad del inicio sale **«GPS celular»** cuando el mapa sigue al celular.
- **Ajustes → Mapa y clima → GPS del celular (Bluetooth)**: estado, nombre del Bluetooth de la radio, celulares emparejados,
  **Reintentar** y **Hacer visible la radio** para emparejar.

![Ajustes del GPS del celular](capturas/ajustes_gps.png)
![Diagnóstico](capturas/gps_diagnostico.png)

### Qué cambió en el celular (MAOZ GPS 2.0, `is.gd/maozgps`)
- Prueba seis formas de conectar y recuerda la que funcionó. También acepta que la radio lo llame.
- Dice en palabras simples por qué no conecta y qué hacer.
- **Probar conexión**: revisa paso a paso (emparejado, servicios que anuncia la radio, cada forma de conectar) y da un resultado que se puede copiar.
- **Empezar solo al subir al carro** (opcional): al conectarse a la radio empieza a enviar y al bajarte se detiene. Si Android no lo deja
  (falta «Permitir todo el tiempo» en la ubicación), sale una notificación: un toque y empieza.
- Sigue enviando con la pantalla bloqueada; la notificación tiene el botón **Detener**.

![MAOZ GPS en el celular](capturas/maoz_gps_celular.png)

**Ojo:** algunas radios chinas tienen **dos Bluetooth**: uno para llamadas y música, y otro de Android. Si en el diagnóstico de la radio
tu Android no aparece en «Celulares emparejados», empareja el celular con el nombre que muestra MAOZ ahí.

## Novedades 3.3
### Se lee todo
Las tarjetas, las ventanas (como «Diagnóstico del mapa») y los mensajes ya **no son transparentes**: antes el texto se mezclaba
con las manchas moradas del fondo. Queda el brillo del vidrio, pero con fondo casi sólido y letras más claras.

| Ventana | Inicio |
|---|---|
| ![Ventana](capturas/dialogo.png) | ![Inicio](capturas/inicio_oscuro.png) |

### Buscador tipo Waze, con recomendaciones
Toca **Ir a…** (o di «abre el mapa»). Se abre a pantalla completa:
- **Recomendado para ti**: MAOZ aprende a dónde vas según **el día y la hora** (sin internet, solo en la pantalla). Ejemplo:
  «Clínica Kennedy · Sueles ir los miércoles a esta hora · ~14 min». Por la tarde propone **Casa** y por la mañana **Trabajo**.
- **Casa y Trabajo** con el tiempo estimado; mantén presionado para guardarlos con tu ubicación actual.
- **Cerca de ti**: Farmacias, Hospitales y clínicas, Gasolina, Comida, Parqueo y Café, con distancia y minutos.
- Mientras escribes, **tus lugares primero** (los que ya visitaste) y después las sugerencias del mapa: «mal» → Mall del Sol.
- El **micrófono** de arriba dicta el destino.
- Al encender, si hay un destino muy probable, sale un aviso **«¿Vamos a …?»**: tócalo y arranca la ruta.

| Recomendaciones | Escribiendo | Farmacias cerca |
|---|---|---|
| ![Buscador](capturas/buscador.png) | ![Escribiendo](capturas/buscador_mal.png) | ![Farmacias](capturas/farmacias.png) |

### Guía a pantalla completa
Al empezar una ruta, el mapa ocupa toda la pantalla: **flecha grande** con la distancia y la calle, «luego…» cuando dos giros
vienen seguidos, **hora de llegada**, minutos y kilómetros, tu **velocidad** (se pone roja al pasar el límite), centrar y Jarvis.
**←** vuelve al inicio sin cortar la ruta (toca la barra de la ruta en el mapa para volver a pantalla completa); **Terminar** la corta.

![Navegación](capturas/navegacion.png)

### Avisos
Arriba de la pantalla, grandes y opacos, se cierran solos o al tocarlos:
- **Velocidad**: al pasar el límite (110 por defecto), rojo y por voz. Si estás en otra app, sale como notificación del sistema.
- **Descanso** tras 2 horas de manejo seguido.
- **Resumen del viaje** al estacionar: «Viaje: 12,4 km en 25 min · Hoy llevas 48 km».
- **GPS del celular** conectado o perdido (app MAOZ GPS).
- **Llegaste a tu destino**.
- **¿Vamos a …?** (recomendación al encender).
Todo se ajusta en **Ajustes → Mapa y clima → Avisos de MAOZ** (límite: apagado, 80, 90, 100, 110 o 120; historial de avisos).

| Aviso | Ajustes |
|---|---|
| ![Aviso](capturas/aviso_velocidad.png) | ![Ajustes](capturas/ajustes_avisos.png) |

### Voz que funciona sin internet
Los comandos no funcionaban porque la pantalla **no trae reconocimiento de voz** (o no tiene datos en el carro).
Ahora Jarvis usa, en este orden: la voz de Google si hay internet; si no, la **voz sin internet** (Vosk, español, 39 MB que se
descargan **una sola vez con Wi-Fi**: botón «Descargar voz sin internet» en Jarvis o en Ajustes de Jarvis); y si no, el reconocedor
del sistema. Si algo falta, Jarvis dice **qué** falta y muestra el botón para arreglarlo. En **Ajustes de Jarvis** hay **Probar el
micrófono** (dice si llega sonido) y el estado de cada pieza.
También entiende más formas: «avísame a ciento diez», «pon la alerta en noventa», «más alto», «¿cuánto falta?», «pantalla completa»,
«recomiéndame», «farmacia cercana», «hospital más cercano», «pon Spotify».

![Jarvis](capturas/jarvis.png)

## Novedades 3.2
### GPS del celular por Bluetooth (en tiempo real)
Si emparejas un celular Android con la pantalla y abres **MAOZ GPS** en ese celular, MAOZ usa su ubicación en vivo:
la flecha se mueve, la velocidad y el kilometraje se actualizan, y la navegación guía con el mapa sin conexión.
Pasos: 1) empareja el celular con la pantalla en Bluetooth; 2) abre MAOZ GPS en el celular, toca **Elegir la pantalla del carro**
y luego **Iniciar envío**; 3) deja el celular en el tablero con el GPS encendido. El envío no usa internet ni datos.
Si no llega señal del celular, MAOZ vuelve a usar el GPS de la pantalla.

### Aviso de velocidad
Al pasar **110 km/h** (por defecto) MAOZ avisa en pantalla y por voz. Puedes cambiarlo diciendo
**«avísame a 100»** o apagarlo con **«apaga la alerta de velocidad»**.

## Novedades 3.1
### Guía paso a paso
La primera vez que abres la 3.1 aparece **«¡Hola, Mao! Bienvenido a MAOZ»** y Jarvis te saluda. En cada paso tocas el botón morado:
te lleva justo al lugar (ajustes, permisos, Bluetooth, WiFi…), haces lo que pide y vuelves con la flecha de atrás. La tarjeta te espera
y pone un **visto verde** cuando el paso quedó. Pasos: tu nombre, MAOZ como inicio, permisos, canción que suena, iPhone por Bluetooth,
punto de acceso del iPhone, CarPlay con T-Link, mapa sin internet, kilometraje del tablero, voz sin internet, «Hola Jarvis», tu sonido
y tus fotos. Puedes tocar **Salir** cuando quieras: recuerda el paso. Para volver: **Jarvis → Guía** o di **«abre la guía»**.

| Guía | Un paso |
|---|---|
| ![Guía](capturas/guia.png) | ![Paso](capturas/guia_paso.png) |

### Tus fotos en lugar del carro
La tarjeta de la izquierda puede mostrar **tus fotos** (con tu esposa, la familia…) que van pasando solas con un fundido suave.
- **Desde el iPhone (recomendado):** mantén presionada la tarjeta → «Agregar fotos desde el iPhone». Con la pantalla en el punto de acceso
  del iPhone, escanea el código con la cámara, toca **Elegir fotos**, marca las que quieras y **Enviar a MAOZ**. Se achican en el iPhone
  antes de enviarse (rápido, sin internet, ocupan poco). Hasta 200 fotos.
- **Desde una memoria USB:** mantén presionada la tarjeta → «Agregar fotos desde memoria o USB».
- Mantén presionada la tarjeta para **cambiar entre fotos y carro**, elegir cada cuánto cambian (5, 8, 15 o 30 s) o borrarlas.
  Toca la foto para pasar a la siguiente. También por voz: **«pon mis fotos»** / **«muestra el carro»**.

| En la pantalla | En el iPhone |
|---|---|
| ![Fotos](capturas/inicio_fotos.png) | ![iPhone](capturas/iphone_fotos.png) |

## Jarvis (asistente de voz sin IA, sin cuentas y sin pagos)
Toca **Jarvis** en la barra o di **«Hola Jarvis»**. Responde «Hola Mao, ¿en qué te puedo ayudar?» con la voz del sistema (grave).

- **Lugares:** «llévame al Mall del Sol», «pon la ubicación Urbanización La Joya», «llévame a casa», «gasolinera más cercana»,
  «farmacia cercana», «cancela la ruta». Busca en el mapa incluido, sin datos.
- **Volumen:** «volumen a 20», «sube el volumen a 40», «baja el volumen», «silencio».
- **Música:** «pausa», «reproduce», «siguiente», «anterior», «abre Spotify».
- **Sonido:** «modo reggaetón / trap / pop / bachata», «sube el bajo», «más voz», «abre el ecualizador».
- **Viaje:** «¿a qué velocidad voy?», «¿cuánto he recorrido hoy?», «¿qué hora es?».
- **Apps y tema:** «abre la cámara», «abre Waze», «tema claro», «tema oscuro». **Llamadas:** con Siri.

**«Hola Jarvis»:** en Jarvis → Ajustes → «Enseñarle mi voz», di la frase 3 veces con la música apagada. Desde ahí, la escucha
funciona en la pantalla, sin internet. Solo escucha mientras MAOZ está a la vista y suelta el micrófono al abrir otra app o en llamadas.
Si se activa solo, baja la sensibilidad; si no te escucha, súbela.

Para entender la orden que dices después de «Hola Jarvis» se usa el reconocimiento de voz de Google de la pantalla. Para que no use datos:
Ajustes de Android → Idioma y entrada → Voz de Google → **Reconocimiento sin conexión** → descarga **Español**.

## Sonido (ecualizador)
Toca **Sonido**: estilos listos (**Normal, Reggaetón, Trap, Pop, Bachata, Voz clara**) y tres perillas fáciles: **Bajo**, **Voz** e
**Instrumentos**. **Volumen extra** sube el máximo, y **Proteger parlantes** (encendido) quita el retumbe muy grave que hace vibrar las puertas.
Si con el Bluetooth no cambia nada, la pantalla manda ese audio por fuera de Android; en ese caso usa el ecualizador de fábrica del carro.

## Ubicaciones de WhatsApp
1. Conecta la pantalla al punto de acceso del iPhone y toca **Jarvis → Recibir ubicación**: aparece un código y una dirección (ej. `172.20.10.2:8765`).
2. Ábrela en Safari (consejo: Compartir → «Agregar a inicio» para tenerla a un toque).
3. En WhatsApp toca la ubicación → ábrela en Google Maps o Apple Maps → Compartir → Copiar.
4. En la página de MAOZ, mantén presionado el cuadro → Pegar → **Llevarme**. La pantalla empieza a guiarte.
Sirve con enlaces de Google Maps, Apple Maps, Waze, coordenadas o una dirección escrita.

## Instalar
1. En el navegador de la pantalla del carro escribe: **`is.gd/maozapk`**
   (enlace largo: `https://raw.githubusercontent.com/vaniteraec/vanitera/claude/beautiful-franklin-vdsba4/maoz/MAOZ.apk`)
2. Acepta la descarga e instala encima de la versión anterior (si pide permiso para "orígenes desconocidos", actívalo para el navegador).
3. Presiona **Inicio** y elige **MAOZ → Siempre**.
4. Acepta los permisos de **ubicación** (mapa y velocímetro), **almacenamiento** (mapa) y **micrófono** (Jarvis).
5. Para ver la canción: Ajustes → Música → activa **Acceso a notificaciones** para MAOZ.
6. Foto del carro: la foto que viene tiene la placa difuminada (el repositorio es público). Para usar tu foto original,
   toca la foto del carro y elige la tuya; se queda solo en la pantalla.

## Recomendado en la pantalla (no lo puede cambiar el launcher)
- Ajustes del sistema → USB: déjalo solo para carga si no quieres que CarPlay por cable se abra solo.

## Compilar
`ANDROID_ALL_JAR=/ruta/android-all-14-robolectric-10818077.jar ./build.sh` (jar de Maven Central `org.robolectric:android-all`).
