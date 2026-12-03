# Montaje Arduino y aplicación Android

Esta guía describe el prototipo Wi-Fi de banco con TMP36 y puente Windows. El montaje final del invernadero requiere integrar el ESP32, el DHT11 y los actuadores confirmados. La conexión de la aplicación es Wi-Fi.

## 1. Revisa la maqueta antes de alimentar

La imagen muestra un montaje tipo Uno R3. Confirma que la placa diga **UNO R3**, o identifica el modelo real. Lee también el código impreso en el sensor. Este sketch usa un **TMP36 analógico** con referencia nominal de 5 V. Si el sensor dice LM35, TMP35 u otro código, la conversión o el pinout pueden cambiar.

| Elemento | Conexión que se aprecia en el dibujo |
|---|---|
| TMP36, cara plana hacia ti | Izquierda a 5 V, centro a A2, derecha a GND. Contrasta con la ficha de tu componente. |
| LED azul | D4, con resistencia en serie y retorno a GND. |
| LED verde | D3, con resistencia en serie y retorno a GND. |
| LED rojo | D2, con resistencia en serie y retorno a GND. |

Desconecta el USB antes de mover cables. Revisa continuidad de los rieles, polaridad y una resistencia por LED. Trabaja solo con la maqueta de baja tensión alimentada por USB. Usa las salidas para LED. No conectes una carga doméstica, un motor o un calefactor a estos pines.

## 2. Carga el código C++

1. Descarga [Arduino IDE 2](https://www.arduino.cc/en/software/). Abre el gestor de placas y comprueba que **Arduino AVR Boards** esté instalado.
2. Conecta el Uno con un cable USB de datos. Selecciona **Herramientas → Placa → Arduino AVR Boards → Arduino Uno** y anota **Herramientas → Puerto**, por ejemplo `COM5`.
3. Abre [TemperaturaUno.ino](arduino/TemperaturaUno/TemperaturaUno.ino). Pulsa **Verificar** y luego **Subir**.
4. A temperatura ambiente de 20 a menos de 30 °C debería encenderse el verde. Bajo 20 °C corresponde el azul y desde 30 °C el rojo. El sketch responde a peticiones serie a 9600 baudios. El monitor serie puede quedar en blanco porque la placa espera una petición válida. Ciérralo antes de iniciar el puente.

## 3. Conecta Android por Wi-Fi

Recorrido físico: **TMP36 → Uno → USB serie → PC → HTTPS por Wi-Fi → Android**. El PC debe estar encendido y conectado al Uno. El teléfono y el PC tienen que poder verse en la misma red local. Una red de invitados o del instituto puede aislar equipos. Para el ensayo usa una red privada autorizada.

1. Usa [Python para Windows](https://www.python.org/downloads/windows/). Si ya tienes Python, comprueba `python --version`. En PowerShell, abre la carpeta **Temperatura-TI3042** y ejecuta:

   ```powershell
   python -m venv .venv
   .\.venv\Scripts\python.exe -m pip install pyserial cryptography
   ipconfig
   ```

2. Busca en `ipconfig` la IPv4 local del PC en el adaptador que comparte red con el teléfono. Reemplaza la IP y COM de ejemplo:

   ```powershell
   .\.venv\Scripts\python.exe .\puente\puente.py 192.168.1.25 --com COM5
   ```

3. La consola muestra la huella SHA-256. Los archivos `puente\.local\lectura.token` y `control.token` son claves separadas. Copia la huella directamente desde el PC. Comparte la clave de lectura únicamente con los usuarios autorizados y reserva la clave de control para el administrador. El certificado y las claves permanecen fuera de Git. Si Windows pregunta por el acceso al puente, limita el acceso al perfil de red privada. No abras el puerto en el router.
4. Instala el APK de prueba actualizado o ejecuta la configuración `app` desde Android Studio. Entra con la cuenta de administrador. En **Monitoreo → Conectar por Wi-Fi**, ingresa IP, huella y clave de control. Si Android solicita permiso de red local, concédelo y toca de nuevo **Abrir conexión Wi-Fi**.
5. Comprueba la temperatura en °C. Pulsa **Activar** para forzar el LED rojo hasta 15 segundos y **Desactivar** para devolverlo al control por temperatura. Si la temperatura está sobre el umbral, el LED rojo puede seguir encendido en automático. La confirmación indica que el firmware aceptó el modo manual. Observa el LED para verificar el efecto físico.
6. Para probar el rol Usuario final, el administrador crea la cuenta en Monitoreo. Luego inicia sesión como usuario final y usa la clave de lectura. La app conserva las claves del puente durante la sesión y las vuelve a pedir al abrir otra sesión. El puente también comprueba el permiso de control de forma independiente.

Si cambia la dirección del PC, detén el puente, renombra la carpeta ignorada `puente\.local` y arranca con la IP nueva. Se generan otro certificado y otras claves. El archivo SQLite anterior queda en la carpeta renombrada. Si el COM está ocupado, cierra el Monitor Serie. Si ves **Desconectado**, revisa IP, huella, clave, COM y que el teléfono pueda comunicarse con el PC.

## 4. Cifrado de datos

- **En tránsito.** Android y el puente usan HTTPS con TLS y verifican la huella SHA-256 y la IP del certificado. El archivado utiliza esa misma conexión. El tramo físico USB del prototipo usa CRC para detectar errores de transmisión. La integración Wi-Fi directa con el ESP32 tiene que conservar la validación TLS.
- **En reposo en Android.** AES-256-GCM protege el contenido de cada lectura en SQLite. Android Keystore gestiona una clave de cifrado y otra para calcular referencias HMAC. La app migra las lecturas existentes al abrir el historial. SQLite conserva metadatos técnicos como cantidad, orden y estado de sincronización.
- **En reposo en el PC.** El puente cifra cada lectura con AES-256-GCM antes de insertarla en SQLite. Windows DPAPI protege las claves en `puente/.local/archivo.clave.dpapi`, asociadas al usuario de Windows que inicia el puente. Usa esa misma cuenta para abrir el archivo después de reiniciar. Guarda la clave protegida junto con la base en las copias autorizadas.
- Las migraciones sobrescriben las celdas antiguas al eliminarlas. Una copia o respaldo creado antes de la migración conserva la protección que tenía al crearse.

## 5. Qué mostrar al profesor

| Rúbrica | Evidencia |
|---|---|
| 3.1.1.1–2, envío e integridad | Demuestra que una huella o clave incorrecta impide el enlace. El canal Android–PC usa HTTPS con verificación de la huella y nombre/IP del certificado. Por serie, CRC-16 detecta corrupción accidental. Un identificador enlaza la respuesta con la solicitud. CRC no sustituye a TLS ni autentica. |
| 3.1.1.3–4, reconexión y almacenamiento temporal | Apaga solo el Wi-Fi del teléfono durante 20 segundos, deja el Uno alimentado y restablece el Wi-Fi. La app vuelve a consultar automáticamente con pausas crecientes cuando hay fallos. El Uno retiene 30 muestras válidas en RAM, alrededor de un minuto en condiciones normales. Si apagas el Uno, se pierde ese búfer. SQLite conserva hasta 200 filas en el teléfono. |
| 3.1.2.5–6 y 3.1.3.8–9, serie de ida y vuelta | Solicita una lectura o una orden desde Android. Explica que el PC entrega la trama por USB serie al microcontrolador y devuelve su respuesta a Android. El tramo Android–PC es HTTPS. Si el docente requiere Android–Uno por serie directa, confirma si acepta el puente para los puntos de envío y recepción. |
| 3.1.2.7, sincronización externa | Las lecturas reales se guardan en SQLite del teléfono con un identificador. En una sesión Wi-Fi de administrador, se copian las pendientes al archivo externo `puente\.local\archivo.sqlite3` del PC. Solo se marcan como archivadas tras confirmación. El mismo identificador evita duplicados si hay reintentos. Para demostrarlo, interrumpe el Wi-Fi y mostrar cómo las lecturas recuperadas se archivan al volver. |
| 3.1.3.10, energía | Mide el Uno con un medidor USB y registra el consumo con el LED apagado y encendido. En el teléfono registra el consumo durante un intervalo fijo con el mismo brillo. El muestreo es de 2 s, la consulta Wi-Fi de aproximadamente 3 s más tiempo de intercambio y la reconexión aplica espera creciente. Aún faltan mediciones reales. |
| 3.1.4.11–13, seguridad, privacidad y continuidad | Relaciona TLS, credenciales separadas, permisos mínimos y control de órdenes con las directrices [ISO/IEC 27400](https://www.iso.org/standard/44373.html). El archivo del PC guarda identificador de muestra y temperatura, sin usuario ni contraseña. Si se pierde el enlace, la app conserva el historial y deshabilita control al detectar la caída. No reenvía órdenes antiguas tras recuperar conexión. El LED vuelve a modo térmico cuando vence el control manual. En desconexiones largas solo se recuperan las muestras que aún estén en el búfer. |

Este prototipo usa un único Uno por instalación. Para cambiar de placa en el mismo teléfono o archivar varias placas se necesitaría un identificador estable por dispositivo además del contador de arranque. Las horas de muestras recuperadas son aproximadas porque el Uno no tiene un reloj de calendario en el montaje.

## 6. Firebase

Para mostrar almacenamiento externo en la misma red, el archivo del PC funciona sin Internet ni cuentas de nube. Si la evaluación exige sincronización en **la nube**, usa [Cloud Firestore](https://firebase.google.com/docs/firestore/quickstart) solo para telemetría. El flujo Wi-Fi/serie sigue funcionando localmente. Usa Firebase Auth, reglas por usuario/dispositivo y un ID estable por lectura. Firestore ofrece [persistencia y sincronización sin conexión](https://firebase.google.com/docs/firestore/manage-data/enable-offline) en Android. Evita usar su cola para órdenes de actuadores, porque una orden vieja podría enviarse al reconectar. El APK actual usa el archivo del PC y no requiere configurar Firebase.
