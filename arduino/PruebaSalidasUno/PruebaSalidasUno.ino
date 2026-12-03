// Prueba de señales con los LED ya instalados. Deja los motores desconectados.
constexpr byte LED_VENTILACION = 4;
constexpr byte LED_RIEGO = 2;
constexpr byte VENTILACION = 7;
constexpr byte RIEGO = 10;

void setup() {
  Serial.begin(9600);
  const byte pines[] = {LED_VENTILACION, LED_RIEGO, VENTILACION, RIEGO};
  for (byte pin : pines) {
    digitalWrite(pin, LOW);
    pinMode(pin, OUTPUT);
  }
  Serial.println(F("Prueba de salidas con LED. Envia V para ventilacion o R para riego."));
}

void loop() {
  const int orden = Serial.read();
  if (orden != 'V' && orden != 'R') return;

  const bool ventilar = orden == 'V';
  const byte salida = ventilar ? VENTILACION : RIEGO;
  const byte indicador = ventilar ? LED_VENTILACION : LED_RIEGO;
  digitalWrite(salida, HIGH);
  digitalWrite(indicador, HIGH);
  Serial.println(ventilar ? F("D7 activo. LED azul.") : F("D10 activo. LED rojo."));
  delay(3000);
  digitalWrite(salida, LOW);
  digitalWrite(indicador, LOW);
  Serial.println(F("Salida apagada."));
}
