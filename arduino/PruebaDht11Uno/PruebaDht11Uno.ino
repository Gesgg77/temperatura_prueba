#include <DHT.h>

constexpr uint8_t PIN_DATA = 5;
DHT dht(PIN_DATA, DHT11);

void setup() {
  Serial.begin(9600);
  dht.begin();
  Serial.println(F("Prueba DHT11 en el pin DIGITAL 5"));
}

void loop() {
  delay(2000);
  const float humedad = dht.readHumidity();
  const float temperatura = dht.readTemperature();

  if (isnan(humedad) || isnan(temperatura)) {
    Serial.println(F("Error DHT11: revisa VCC, DATA y GND."));
    return;
  }

  Serial.print(F("Temperatura: "));
  Serial.print(temperatura, 1);
  Serial.print(F(" C | Humedad del aire: "));
  Serial.print(humedad, 1);
  Serial.println(F(" %"));
}
