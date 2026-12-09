# MAOZ 2.1: launcher para Chevrolet Sail 1.4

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
- En el centro, el mapa siempre activo con los botones **Android Auto** y **CarPlay** (abren T-Link 5; mantén presionado para elegir otra app).
  La navegación integrada guía sin cerrar el mapa y la música sigue sonando.
- Tarjeta del carro: foto de tu Sail con sombra debajo y el nombre **"Chevrolet Sail 1.4"**, sin año. Velocímetro en km/h, sin clima ni temperatura.
- Barra inferior: **Bluetooth, Cámara, Navegador, Archivos, Spotify, Voz, Ajustes y Apps** (sin Radio).
  La cámara de reversa del sistema no se toca: sigue saliendo sola al poner reversa.
- **Carátulas de Spotify** por Bluetooth (cada carátula se baja una sola vez) y audio Bluetooth como parlante.
- **No se actualiza solo** y no busca actualizaciones: las versiones nuevas te las paso yo.

## Comandos de voz (sin IA, sin cuentas, sin pagar nada)
Toca **Voz** en la barra inferior y di una orden. MAOZ compara lo que dijiste con una lista fija de órdenes,
así que no usa inteligencia artificial ni pide iniciar sesión. Solo escucha cuando tocas el botón: nada queda corriendo de fondo.

- **Apps:** «abre Spotify», «abre CarPlay», «abre la cámara», «abre Bluetooth», «abre Waze» (o cualquier app instalada, por su nombre).
- **Ir a un lugar:** «llévame a Manta», «ve a Avenida Quito», «llévame a casa», «gasolinera más cercana», «farmacia cercana»,
  «parqueadero», «cancela la ruta». Busca primero en el mapa incluido, sin datos.
- **Volumen:** «volumen a 20», «sube el volumen a 40», «baja el volumen», «volumen al máximo», «silencio».
  Si la barra de volumen de tu pantalla va de 0 a 30 o 40, el número que dices es el mismo de la barra.
- **Música:** «pausa», «reproduce», «siguiente», «anterior».
- **Tema:** «tema claro», «tema oscuro».
- **Llamadas:** se dejan a Siri desde CarPlay.

El reconocimiento de voz lo hace el servicio de Google de la pantalla. MAOZ le pide trabajar sin conexión. Si el español
no está descargado, usa un poquito de datos por cada orden. Para que no use nada: Ajustes de Android → Idioma y entrada →
Voz de Google → **Reconocimiento de voz sin conexión** → descarga **Español**.

## Instalar
1. En el navegador de la pantalla del carro escribe: **`is.gd/maozapk`**
   (enlace largo: `https://raw.githubusercontent.com/vaniteraec/vanitera/claude/beautiful-franklin-vdsba4/maoz/MAOZ.apk`)
2. Acepta la descarga e instala encima de la versión anterior (si pide permiso para "orígenes desconocidos", actívalo para el navegador).
3. Presiona **Inicio** y elige **MAOZ → Siempre**.
4. Acepta los permisos de **ubicación** (mapa y velocímetro), **almacenamiento** (mapa) y **micrófono** (comandos de voz).
5. Para ver la canción: Ajustes → Música → activa **Acceso a notificaciones** para MAOZ.
6. Foto del carro: la foto que viene tiene la placa difuminada (el repositorio es público). Para usar tu foto original,
   toca la foto del carro y elige la tuya; se queda solo en la pantalla.

## Recomendado en la pantalla (no lo puede cambiar el launcher)
- Ajustes del sistema → USB: déjalo solo para carga si no quieres que CarPlay por cable se abra solo.

## Compilar
`ANDROID_ALL_JAR=/ruta/android-all-14-robolectric-10818077.jar ./build.sh` (jar de Maven Central `org.robolectric:android-all`).
