# Invernadero con monitoreo por Wi-Fi · TI3042

El Arduino Uno lee un DHT11 y muestra la temperatura y la humedad del aire en una LCD 16×2. El ESP32 actúa como puente entre el Uno y la app Android. La app ofrece simulación, roles de usuario e historial cifrado.

| Componente | Código |
| --- | --- |
| App Android | [`app/`](app/) |
| Arduino Uno | [`InvernaderoUno.ino`](arduino/InvernaderoUno/InvernaderoUno.ino) |
| ESP32 | [`InvernaderoEsp32.ino`](arduino/InvernaderoEsp32/InvernaderoEsp32.ino) |
| Pruebas de banco | [`arduino/`](arduino/) |
| Montaje y configuración | [`GUIA-INVERNADERO.md`](GUIA-INVERNADERO.md) |

Abre la raíz del repositorio en Android Studio. Para probar la interfaz sin el montaje, inicia sesión y selecciona **Probar simulación**. Para configurar el ESP32, sigue la guía y genera `secretos.h` localmente.

La lectura local del DHT11 y la pantalla LCD se demostraron en el montaje. La conexión Wi-Fi con lecturas reales y el funcionamiento de la bomba y el ventilador todavía se deben verificar en la maqueta.
