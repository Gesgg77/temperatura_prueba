#include <DHT.h>

DHT dht(12, DHT11);

const byte AZUL = 4;
const byte VERDE = 3;
const byte ROJO = 2;

void setup() {
  Serial.begin(9600);
  dht.begin();
  const byte leds[] = {AZUL, VERDE, ROJO};

  for (byte pin : leds) {
    pinMode(pin, OUTPUT);
    digitalWrite(pin, HIGH);
    delay(600);
    digitalWrite(pin, LOW);
  }
}

void loop() {
  delay(2500);
  Serial.print(F("Suelo ADC = "));
  Serial.println(analogRead(A0));

  float temperatura = dht.readTemperature();
  float humedad = dht.readHumidity();
  bool lecturaValida = !isnan(temperatura) && !isnan(humedad);

  digitalWrite(AZUL, lecturaValida && temperatura < 20);
  digitalWrite(VERDE, lecturaValida && temperatura >= 20 && temperatura < 30);
  digitalWrite(ROJO, lecturaValida && temperatura >= 30);

  if (!lecturaValida) {
    Serial.println(F("Error DHT11"));
    return;
  }

  Serial.print(temperatura, 1);
  Serial.print(F(" C | Humedad del aire "));
  Serial.print(humedad, 1);
  Serial.println(F(" %"));
}
