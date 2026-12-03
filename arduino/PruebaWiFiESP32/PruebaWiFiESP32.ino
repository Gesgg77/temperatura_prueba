#include <WiFi.h>

void setup() {
  Serial.begin(115200);
  WiFi.mode(WIFI_STA);
}

void loop() {
  Serial.println("ESP32: buscando redes Wi-Fi...");
  const int cantidad = WiFi.scanNetworks();

  if (cantidad > 0) {
    Serial.print("Prueba OK. Redes Wi-Fi detectadas: ");
    Serial.println(cantidad);
  } else if (cantidad == 0) {
    Serial.println("Busqueda terminada. No se detectaron redes Wi-Fi.");
  } else {
    Serial.print("Error de busqueda. Codigo: ");
    Serial.println(cantidad);
  }

  WiFi.scanDelete();
  delay(5000);
}
