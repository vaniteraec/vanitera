# GPS Carro

App Android que comparte en tiempo real el GPS del teléfono con la radio del carro (pantalla JVX con Android 8) a través del hotspot del teléfono.

**Descarga:** https://github.com/vaniteraec/vanitera/releases/latest/download/GPSCarro.apk

Es un solo APK para los dos equipos:

- **Teléfono (Samsung Galaxy A17, Android 16):** modo TELÉFONO. Lee el GPS una vez por segundo y lo envía por UDP a la radio.
- **Radio (Android 8):** modo RADIO. Recibe la ubicación y la publica como ubicación simulada, así Waze, Google Maps y el navegador de la radio la usan como su propio GPS.

## Uso

1. Instala el APK en el teléfono y en la radio (permitir "orígenes desconocidos").
2. Teléfono: activa el hotspot y la ubicación, abre GPS Carro, elige TELÉFONO y toca Iniciar.
3. Radio: conéctala por Wi-Fi al hotspot del teléfono. Activa las Opciones de desarrollador y en "Seleccionar app de ubicación simulada" elige GPS Carro. Abre GPS Carro, elige RADIO y toca Iniciar. Desde ahí arranca sola cada vez que se enciende la radio.

## Detalles técnicos

- Puertos UDP: 47005 (teléfono) y 47006 (radio). La radio saluda a la puerta de enlace del hotspot y el teléfono le responde directo, además de enviar por broadcast.
- Sin dependencias externas, Java puro, minSdk 26, targetSdk 35.
- Se compila con GitHub Actions (`.github/workflows/gps-carro.yml`) y el APK se publica en Releases.
