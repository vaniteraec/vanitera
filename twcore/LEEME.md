# TW Core 2.0: launcher ligero para pantallas Android 8.1 de carro

Launcher (pantalla de inicio) minimalista estilo terminal/Arch para estéreos chinos con
**Android 8.1 y 4 núcleos** (plataforma TS7). Pesa **~55 KB**, sin animaciones, sin servicios
en segundo plano, sin publicidad. Trae **ecualizador integrado**.

![inicio](capturas/inicio.png)

## Instalar (paso a paso)
1. En la pantalla, abre **Google Chrome** y entra a este enlace:
   ```
   https://raw.githubusercontent.com/vaniteraec/vanitera/claude/beautiful-franklin-vdsba4/twcore/TWCore.apk
   ```
2. Chrome descarga `TWCore.apk`. Si avisa "este tipo de archivo puede dañar…", toca **Aceptar/Descargar igual**.
3. Abre el archivo con la app **Instalador APK** (o desde la notificación de descarga).
   Si pide permitir **orígenes desconocidos**, actívalo y vuelve a abrirlo.
4. Toca **Instalar** y luego **Abrir**.
5. Presiona el botón físico/táctil de **Inicio (la casita)**. Android pregunta qué launcher usar:
   elige **TW Core** y toca **Siempre**.

> **Actualizar de una versión anterior:** solo repite los pasos 1–4. Se instala encima y
> conserva tus accesos configurados.

## ¿Se pierde la cámara de reversa u otras apps?
**No.** Instalar un launcher **no borra** ninguna app ni toca la cámara. La cámara de reversa la
activa el **sistema** por el cable de reversa cuando metes retro — funciona con cualquier launcher.
Además, el botón **Vehículo** abre los *Ajustes del vehículo* (donde configuras la cámara, el brillo,
los sensores, etc.).

## Accesos (cuadrícula de 9)
| Acceso | Qué hace |
|---|---|
| Navegación | Abre Waze/Maps. Si no tienes ninguno, ofrece **instalarlo** de la tienda |
| Música | Abre tu reproductor/Spotify. Si falta, ofrece **instalar Spotify** |
| CarPlay | Abre T-Link 5 / Do Phone Play / ZLink (ver nota abajo) |
| Bluetooth | Abre la app Bluetooth del estéreo |
| Radio | Abre la radio |
| Cámara | Abre la cámara/AVIN/AUX para verla a mano |
| Ecualizador | **Ecualizador integrado** (5 bandas + graves + envolvente) |
| Vehículo | Abre los *Ajustes del vehículo* (cámara, brillo, canbus…) |
| Apps | Todas las apps, con buscador |

- **Mantén presionado** un acceso para asignarle **otra app** (o volver a "automático").
- **Mantén presionado el reloj** → menú: cambiar launcher, ajustes de Android, voz, reset…
- Panel izquierdo (*neofetch*): **Android real, chip, RAM y almacenamiento reales**.
- Botones ⏮ ⏯ ⏭ controlan la música que suene (por Bluetooth también) y 🎤 es voz.
- **[ liberar RAM ]** cierra apps en segundo plano para que vaya más fluido.

### Ecualizador
Usa el ecualizador global de Android, así que afecta a Spotify, YouTube, radio, etc.
Trae presets (Rock, Pop, Jazz…), graves y sonido envolvente. **Importante:** algunas pantallas
tienen su propio **DSP** con prioridad; si no notas el cambio, usa el botón *DSP del sistema*.

### Comandos de voz (necesita la app Google + internet)
"abre bluetooth", "navega a [lugar]", "pon spotify", "siguiente", "pausa", "ecualizador", "libera memoria".

## Abrir CarPlay (u otra app) al encender el carro
Mantén presionado el reloj → **"Auto-abrir al iniciar"** → elige la app (T-Link, DiPlay, ZLink,
música, lo que sea) o **Desactivado**. Esa app se abrirá sola ~2,5 s después de encender.
Para volver al launcher, toca Inicio (casita).

## Sobre CarPlay lento (T-Link)
El launcher **no puede acelerar T-Link ni reemplazar CarPlay**: el CarPlay inalámbrico usa un chip
de Apple y un módulo (Dingwei) dentro de la pantalla; T-Link es solo su interfaz. El acceso
"CarPlay" se puede apuntar (manteniéndolo presionado) a **otra interfaz** si la instalas, p. ej.
**ZLink** o **CarbitLink**, que a veces van más fluidas. Para mejorar el actual: usa **cable**,
baja resolución/FPS en T-Link, y toca **[liberar RAM]** antes de abrirlo.

## Volver a tu launcher original
Mantén presionado el reloj → **Elegir launcher predeterminado** → elige el original.
O en Ajustes → Aplicaciones → TW Core → **Borrar predeterminados**. (También puedes desinstalarlo).

## Compilar
`./build.sh` (requiere `aapt dalvik-exchange apksigner zipalign android-sdk-platform-23` de Ubuntu).
