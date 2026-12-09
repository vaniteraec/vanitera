# MAOZ 1.0 — launcher para Chevrolet Sail 1.4 (2015)

MAOZ es una **versión modificada de [StradaOS](https://github.com/lordnordic-debug/StradaOS)** (de lordnordic-debug),
basada en la versión 2.47.1, bajo la licencia **GNU GPL v3.0** (ver `LICENSE`). El código fuente completo está en esta carpeta.
No está afiliado a StradaOS, Google, Apple ni Chevrolet.

![Inicio de MAOZ](capturas/inicio.png)

## Qué cambia respecto a StradaOS
- Nombre e ícono propios (MAOZ), paquete `com.maoz.launcher`: se instala aparte y no choca con StradaOS.
- **CarPlay**: solo el botón de CarPlay (sin Android Auto). Abre la app de la pantalla (T-Link 5 / ZLink), que conecta inalámbrico.
- **Mapa de Ecuador sin conexión**: al abrir MAOZ por primera vez empieza a descargar `ecuador.map`
  (incluye Guayaquil, Manta, Puerto Viejo y toda Manabí) una sola vez; después el mapa se dibuja sin internet.
- **Navegación integrada** activada: el mapa no se cierra al guiarte y la música sigue sonando.
- **Carátulas de Spotify por Bluetooth**: se buscan por título y artista y se guardan en el equipo (cada carátula se baja una sola vez).
- **Audio Bluetooth como parlante**: al conectar el celular abre un instante la app de Bluetooth y vuelve.
- **Ahorro de datos**: no busca actualizaciones en internet.
- Vehículo de fábrica: "Chevrolet Sail 1.4", etiqueta 2015, velocidad en km/h, idioma español.

## Instalar
1. En el navegador de la pantalla del carro abre:
   `https://raw.githubusercontent.com/vaniteraec/vanitera/claude/beautiful-franklin-vdsba4/maoz/MAOZ.apk`
2. Acepta la descarga e instala (si pide permiso para "orígenes desconocidos", actívalo para el navegador).
3. Presiona **Inicio** y elige **MAOZ → Siempre**.
4. Acepta los permisos de **ubicación** (mapa y velocímetro) y **almacenamiento** (mapa sin conexión).
5. Para ver la canción: Ajustes → Música → activa **Acceso a notificaciones** para MAOZ.
6. Foto del carro: toca el recuadro "Toca para poner la foto de tu vehículo", elige una foto de tu Sail y usa **Quitar fondo**.

## Recomendado en la pantalla (no lo puede cambiar el launcher)
- Ajustes del sistema → USB Peripheral Selection: deja el USB solo para carga si no quieres que CarPlay por cable se abra solo.
- Comparte internet desde el iPhone la primera vez para que se descargue el mapa de Ecuador.

## Compilar
`ANDROID_ALL_JAR=/ruta/android-all-14-robolectric-10818077.jar ./build.sh` (jar de Maven Central `org.robolectric:android-all`).
