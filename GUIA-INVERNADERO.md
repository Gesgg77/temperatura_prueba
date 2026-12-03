# Montaje del invernadero · Uno, ESP32 y Android

**Sensores y actuadores ↔ Arduino Uno (C++) ↔ UART ↔ ESP32 (C++) ↔ Wi-Fi HTTPS ↔ Android (Kotlin).**

El Uno decide el estado de las salidas y conserva las últimas 30 muestras válidas en RAM. El ESP32 recibe peticiones HTTPS, distingue las claves de lectura y control, y pasa las tramas al Uno. La app muestra las lecturas y el estado informado por el Uno, guarda el historial en SQLite cifrado y puede sincronizarlo con el PC. El PC se usa para programar y, opcionalmente, para archivar. La comunicación habitual entre la app y el invernadero es directa.

La foto permite identificar el ESP32, la sonda de tierra con su módulo azul y el ventilador. La pieza negra con boquillas parece una bomba. Hay que confirmar su etiqueta y el modelo de la placa negra antes de usarla como etapa de potencia. La captura de Tinkercad sirve de referencia para los LED del Uno. El sensor del dibujo se reemplaza por el DHT11 indicado por el profesor.

## 1. Empieza por el Uno

1. En Arduino IDE selecciona **Arduino Uno**. Instala **DHT sensor library**, **Adafruit Unified Sensor** y **hd44780** desde el gestor de bibliotecas.
2. Con la placa desconectada y con ayuda del profesor, confirma las etiquetas de pines del DHT11 y conecta primero solo el sensor. El sketch espera DATA en el pin DIGITAL 12. Conserva los LED con su resistencia individual.
3. Abre `arduino/InvernaderoUno/InvernaderoUno.ino`, presiona **Verificar** y luego **Subir**. El Monitor Serie va a **9600**. Debe aparecer temperatura en °C y humedad relativa. El sketch anterior `TemperaturaUno.ino` se mantiene como referencia para la maqueta TMP36.

| Parte | Pin previsto en Uno | Antes de conectar |
|---|---|---|
| LED azul, verde, rojo | D4, D3, D2 | Conserva resistencias y comprueba polaridad. |
| DHT11 | D12 | Confirma VCC, GND y DATA en tu módulo. Si es sensor suelto, verifica la resistencia de pull-up según el montaje. |
| Sonda de tierra con módulo azul | AO a A0 | Verifica alimentación, etiquetas y rango de AO. Calibra con el ADC en tierra seca y húmeda. Cambia los valores de ejemplo y activa SUELO_CALIBRADO solo después de probarlo. |
| Pantalla LCD 16×2 I²C | SDA a A4, SCL a A5 | Usa la LCD de cuatro conexiones que ya probaste. GND va al riel negativo y VCC al riel positivo de 5 V si el módulo está especificado para ese voltaje. |
| Buzzer | D6 | Diseñado para un buzzer activo o un módulo con entrada lógica activa en alto. Verifica tipo y corriente con el profesor. |
| Ventilador y bomba | D7 y D10 a entradas de control | Señales únicamente. La alimentación de cada carga va por su fuente y su etapa de potencia. |

Prueba primero los LED y la pantalla. Ventilador y bomba quedan deshabilitados en el firmware hasta que el profesor confirme el modelo, la fuente, la placa de potencia y su polaridad. Con alimentación desconectada, revisen la etiqueta de voltaje y corriente de ambas cargas y la cara frontal de la placa negra. Mantengan la parte electrónica seca y separada del depósito. No conecten motores directamente a los GPIO. Para ensayar el control sin motores usa salidas de prueba de baja corriente bajo supervisión.

El ventilador se activa automáticamente al llegar a 30 °C, o temporalmente por orden del administrador. Desactivar cancela el modo manual y deja actuar la regla por temperatura. La bomba se activa por orden de administrador solo con suelo calibrado y seco. El pulso dura alrededor de 3 s, con un minuto entre riegos. Fallos de sensores e inicio del sistema mantienen las salidas correspondientes desactivadas.

## 2. Conecta Uno y ESP32 por serie

Para el ESP32 clásico tipo DevKit con GPIO 16 y 17 libres, el código espera **ESP32 RX GPIO16 ↔ Uno TX D9** y **ESP32 TX GPIO17 ↔ Uno RX D8**, ambos a 9600 baudios. Usa un adaptador de nivel lógico UART de 5 V/3,3 V en las señales y GND común. **Nunca conectes el TX de 5 V del Uno directo al RX del ESP32.** Verifica el modelo exacto y evita unir las líneas de alimentación si cada placa tiene su USB. La prueba USB del Uno continúa disponible en D0/D1 mediante su puerto USB.

## 3. Arranca Wi-Fi seguro

1. Instala **esp32 by Espressif Systems** desde el gestor de placas. Si hace falta, añade el índice oficial indicado en la [guía de Espressif](https://docs.espressif.com/projects/arduino-esp32/en/latest/installing.html). Selecciona la placa exacta. Para un DevKit con ESP32 clásico suele usarse **ESP32 Dev Module**.
2. Con permiso para gestionar la red, reserva una IPv4 para la MAC del ESP32 en el router. Si necesitas leerla, carga `arduino/IdentificarEsp32/IdentificarEsp32.ino` y abre el Monitor Serie a 115200. Usa una red privada que permita que el teléfono y el ESP32 se vean.
3. Desde la raíz del proyecto, prepara el certificado. Reemplaza la IP de ejemplo por la reservada:

   ```powershell
   python -m venv .venv
   .\.venv\Scripts\python.exe -m pip install cryptography
   .\.venv\Scripts\python.exe .\arduino\InvernaderoEsp32\preparar_esp32.py 192.168.1.50
   ```

4. El script genera `secretos.h` local con certificado, clave privada y claves de acceso. Copia las claves y la huella de la consola para la prueba. Mantén `secretos.h` y el firmware compilado con tus secretos fuera de Git y de los archivos que compartas. La clave del equipo está incluida en la memoria flash del prototipo. Se requiere protección adicional de la flash para defenderla frente al acceso físico.
5. Verifica y sube `arduino/InvernaderoEsp32/InvernaderoEsp32.ino` al ESP32. Abre su Monitor Serie a 115200 y comprueba que la IP informada coincide con la del certificado. Si cambia, reserva nuevamente esa IP o vuelve a generar `secretos.h` con la nueva dirección.
6. En Android elige **Invernadero · ESP32**. Ingresa su IPv4, huella y clave según el rol. El administrador puede solicitar ventilación y riego. El usuario final consulta las lecturas. Prueba conexión con huella y clave incorrectas y verifica que no se acepten.

## 4. Historial, reconexión y defensa

- Android conserva las lecturas en SQLite con **AES-256-GCM** y claves administradas por Android Keystore. Android verifica el certificado del ESP32 y transmite por **HTTPS/TLS**. La conexión interna Uno–ESP32 usa CRC-16 para detectar corrupción accidental y un identificador para vincular cada confirmación con la solicitud. Ese enlace UART físico no está cifrado. El búfer del Uno está en RAM.
- Si necesitas el almacenamiento externo de la rúbrica, en un PC Windows ejecuta `python .\puente\puente.py IP_DEL_PC --solo-archivo` con `cryptography` instalado. En Android entra como administrador y abre **Agregar archivo externo en PC**. Usa la IPv4, huella y clave de control del PC. Este camino sincroniza los registros en una segunda conexión HTTPS y los guarda cifrados con AES-256-GCM. Windows DPAPI protege la clave del archivo. El PC sigue siendo opcional para monitorear el invernadero.
- Para demostrar reconexión, desconecta solo el Wi-Fi del teléfono unos 20 segundos mientras el Uno sigue encendido. Al volver, comprueba que la app recupera las muestras dentro del búfer y que las archiva al tener el PC configurado. Ninguna orden manual se reenvía automáticamente tras una caída.
- Para la defensa, sigue una lectura desde el DHT11 hasta el historial. Luego manda una orden como administrador y muestra la confirmación. El Uno informa el **estado de su salida**. Para demostrar que el ventilador giró o salió agua, verifica físicamente el actuador con el profesor. Evalúa consumo con medición real antes de dar cifras.

Firebase queda como opción si el profesor exige almacenamiento en nube. Esta versión incluye el archivo externo en Windows para la demostración local.
