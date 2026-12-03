#include <DHT.h>
#include <Wire.h>
#include <hd44780.h>
#include <hd44780ioClass/hd44780_I2Cexp.h>

DHT dht(12, DHT11);
hd44780_I2Cexp lcd;
bool lcdLista = false;

const byte AZUL = 4;
const byte VERDE = 3;
const byte ROJO = 2;

void setup() {
  Serial.begin(9600);
  dht.begin();

  const int estadoLcd = lcd.begin(16, 2);
  lcdLista = estadoLcd == 0;
  if (lcdLista) {
    lcd.print(F("Invernadero"));
    lcd.setCursor(0, 1);
    lcd.print(F("Leyendo aire..."));
  } else {
    Serial.print(F("No se pudo iniciar la LCD. Codigo "));
    Serial.println(estadoLcd);
  }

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
  const float temperatura = dht.readTemperature();
  const float humedad = dht.readHumidity();
  const bool lecturaValida = !isnan(temperatura) && !isnan(humedad);

  digitalWrite(AZUL, lecturaValida && temperatura < 20);
  digitalWrite(VERDE, lecturaValida && temperatura >= 20 && temperatura < 30);
  digitalWrite(ROJO, lecturaValida && temperatura >= 30);

  if (!lecturaValida) {
    Serial.println(F("Error DHT11"));
    if (lcdLista) {
      lcd.setCursor(0, 0);
      lcd.print(F("Error DHT11     "));
      lcd.setCursor(0, 1);
      lcd.print(F("Sin lectura     "));
    }
    return;
  }

  Serial.print(temperatura, 1);
  Serial.print(F(" C | Humedad del aire "));
  Serial.print(humedad, 1);
  Serial.println(F(" %"));

  if (lcdLista) {
    lcd.setCursor(0, 0);
    lcd.print(F("Temp: "));
    lcd.print(temperatura, 1);
    lcd.print(F(" C    "));
    lcd.setCursor(0, 1);
    lcd.print(F("HR: "));
    lcd.print(humedad, 1);
    lcd.print(F(" %      "));
  }
}
