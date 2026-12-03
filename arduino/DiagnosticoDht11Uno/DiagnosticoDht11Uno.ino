constexpr uint8_t PIN_DATA = 12;
constexpr unsigned long LIMITE_US = 220;

// Mide lo que queda del pulso actual. Devuelve 0 si la señal no cambia.
unsigned int duracion(uint8_t nivel) {
  const unsigned long inicio = micros();
  while (digitalRead(PIN_DATA) == nivel) {
    if (micros() - inicio >= LIMITE_US) return 0;
  }
  return static_cast<unsigned int>(micros() - inicio);
}

void setup() {
  pinMode(PIN_DATA, INPUT_PULLUP);
  Serial.begin(9600);
  Serial.print(F("Diagnostico DHT11 en DIGITAL "));
  Serial.println(PIN_DATA);
}

void loop() {
  delay(2500);

  if (digitalRead(PIN_DATA) == LOW) {
    Serial.println(F("DATA queda en LOW antes de la prueba."));
    return;
  }

  Serial.flush();
  digitalWrite(PIN_DATA, LOW);
  pinMode(PIN_DATA, OUTPUT);
  delay(20);
  pinMode(PIN_DATA, INPUT_PULLUP);

  const auto espera = duracion(HIGH);
  if (espera == 0) {
    Serial.println(F("El sensor no responde al pulso de inicio."));
    return;
  }
  const auto respuestaBaja = duracion(LOW);
  const auto respuestaAlta = duracion(HIGH);
  if (respuestaBaja < 40 || respuestaAlta < 40) {
    Serial.println(F("Se detecto actividad, pero el saludo del sensor es invalido."));
    return;
  }

  uint8_t datos[5] = {};
  for (uint8_t bit = 0; bit < 40; ++bit) {
    const auto bajo = duracion(LOW);
    const auto alto = duracion(HIGH);
    if (bajo == 0 || alto == 0) {
      Serial.print(F("El sensor respondio, pero se corto en el bit "));
      Serial.println(bit + 1);
      return;
    }
    datos[bit / 8] = (datos[bit / 8] << 1) | (alto > bajo);
  }

  const auto suma = static_cast<uint8_t>(datos[0] + datos[1] + datos[2] + datos[3]);
  if (suma != datos[4]) {
    Serial.println(F("Llegaron datos, pero fallo la comprobacion de integridad."));
    return;
  }

  Serial.print(F("Trama valida. Bytes recibidos: "));
  for (uint8_t valor : datos) {
    Serial.print(valor);
    Serial.print(' ');
  }
  Serial.println();
}
