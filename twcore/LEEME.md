# TW Core: launcher ligero para pantallas Android de carro

Es un launcher (escritorio) minimalista con estilo terminal/Arch, pensado para estéreos chinos con
**Android 8.1 y 4 núcleos** (plataforma TS7). Pesa **42 KB**, no tiene animaciones ni fondos de pantalla,
no corre servicios en segundo plano y no trae publicidad.

![inicio](capturas/inicio.png)

## Descargar
Abre Chrome en la pantalla y entra a:

```
https://raw.githubusercontent.com/vaniteraec/vanitera/claude/beautiful-franklin-vdsba4/twcore/TWCore.apk
```

Después abre el archivo descargado con **Instalador APK** (si Android lo pide, permite "orígenes desconocidos").
Luego presiona el botón **Inicio (casita)**, elige **TW Core** y luego **Siempre**.

## Qué trae
| Acceso | Qué hace |
|---|---|
| Navegación | Abre Mapas/Waze (lo detecta solo) |
| Música | Abre tu reproductor |
| CarPlay / AA | Abre T-Link 5 / Do Phone Play / ZLink |
| Teléfono | Abre la app Bluetooth del estéreo |
| Radio | Abre la radio |
| Cámara | Abre la app de cámara/AVIN/AUX para verla a mano |
| Voz | Comandos con el micrófono (ver abajo) |
| Ajustes | Ajustes de Android |
| Apps | Todas las apps, con buscador |

- **Mantén presionado** cualquier acceso para asignarle otra app.
- **Mantén presionado el reloj** para abrir el menú: cambiar de launcher, restablecer accesos, etc.
- Panel izquierdo tipo *neofetch*: muestra la **versión real de Android, el chip, la RAM y el almacenamiento reales**.
- Botones ⏮ ⏯ ⏭ que controlan la música que esté sonando.
- **[ liberar RAM ]** cierra las apps que quedaron en segundo plano.

### Comandos de voz (necesita la app Google e internet)
- "abre bluetooth", "abre radio", "abre carplay"
- "navega a Centro Comercial Andino", "llévame a casa"
- "siguiente", "anterior", "pausa", "reproduce"
- "libera memoria"

## Volver al launcher original
Mantén presionado el reloj → **Elegir launcher predeterminado** → elige el original.
También sirve ir a Ajustes → Aplicaciones → TW Core → **Borrar valores predeterminados**.

## Compilar
`./build.sh` (requiere `aapt dalvik-exchange apksigner zipalign android-sdk-platform-23` de Ubuntu).
