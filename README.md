# Invernadero IoT | Android y Arduino

Proyecto académico de Aplicaciones Móviles para IoT (TI3042), orientado al monitoreo ambiental de un invernadero mediante una aplicación Android y un sistema embebido.

**Estado:** prototipo académico con simulación local y demostración de lectura de sensores. La integración física completa aún requiere validación.

## Objetivo

Visualizar temperatura y humedad, consultar el historial de mediciones y explorar el control de actuadores desde una aplicación móvil.

## Arquitectura

```mermaid
flowchart LR
    DHT11 --> UNO[Arduino Uno]
    UNO --> LCD[Pantalla LCD]
    UNO -.-> ESP[ESP32]
    ESP -. Wi-Fi .-> APP[Android / Kotlin]
    APP --> HIST[Historial local]
```

Las líneas discontinuas representan la integración que todavía requiere comprobación de extremo a extremo.

## Tecnologías

| Tecnología | Función |
| --- | --- |
| Kotlin / Android | Interfaz y lógica de la aplicación |
| Arduino Uno | Lectura del sensor |
| DHT11 y LCD 16×2 | Medición y visualización local |
| ESP32 | Puente de comunicación Wi-Fi |
| Gradle | Compilación y pruebas |

## Funcionalidades y alcance

- Monitoreo de temperatura y humedad en modo simulación.
- Acceso local, roles e historial cifrado, según la documentación del proyecto.
- Lectura local del DHT11 y visualización en LCD demostradas en el montaje.
- Pendiente: verificar la conexión Wi-Fi con lecturas reales y la respuesta física de la bomba y el ventilador.

## Estructura del repositorio

| Componente | Código o documentación |
| --- | --- |
| App Android | [app/](app/) |
| Arduino Uno | [InvernaderoUno.ino](arduino/InvernaderoUno/InvernaderoUno.ino) |
| ESP32 | [InvernaderoEsp32.ino](arduino/InvernaderoEsp32/InvernaderoEsp32.ino) |
| Pruebas de banco | [arduino/](arduino/) |
| Montaje y configuración | [Guía del invernadero](GUIA-INVERNADERO.md) |
| Documentación académica | [README-TI3042.md](README-TI3042.md) |
| Guía de conexión | [GUIA-CONEXION-ARDUINO.md](GUIA-CONEXION-ARDUINO.md) |

## Demostración local

1. Clonar el repositorio y abrir su raíz en Android Studio.
2. Sincronizar Gradle y ejecutar la configuración `app` en un emulador o dispositivo de prueba.
3. Iniciar sesión y seleccionar **Probar simulación**.
4. Consultar las mediciones y el historial desde la aplicación.

Para compilar y ejecutar las pruebas unitarias en Windows:

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest
```

Los resultados deben comprobarse en el entorno de desarrollo. Para el montaje físico, consultar la guía del invernadero y crear `secretos.h` localmente sin publicar credenciales. Mantener los actuadores en condiciones seguras hasta validar la comunicación y el control.

## Próximos pasos

- Verificar la transmisión de mediciones reales entre Arduino, ESP32 y Android.
- Validar las confirmaciones de comandos y el comportamiento ante desconexiones.
- Documentar resultados de pruebas y limitaciones del prototipo.

Proyecto educativo; no se presenta como sistema certificado ni listo para producción.
