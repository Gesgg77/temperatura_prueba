#include <Arduino.h>
#include <EEPROM.h>
#include <math.h>
#include <stdlib.h>
#include <string.h>

constexpr uint8_t SENSOR = A2;
constexpr uint8_t AZUL = 4;
constexpr uint8_t VERDE = 3;
constexpr uint8_t ROJO = 2;
constexpr float REFERENCIA_MV = 5000.0;
constexpr uint8_t CAPACIDAD = 30;

struct Muestra {
  uint32_t numero;
  int16_t decimas;
};
struct Entrada {
  char texto[42];
  uint8_t longitud = 0;
  bool descartando = false;
};

Muestra muestras[CAPACIDAD];
uint32_t arranque;
uint32_t numero = 0;
uint32_t ultima;
uint32_t inicioManual;
bool manual = false;
uint8_t siguiente = 0;
uint8_t cantidad = 0;
bool caliente = false;
Entrada usb;

uint16_t crc16(const char* texto) {
  uint16_t crc = 0xffff;
  for (; *texto; ++texto) {
    crc ^= static_cast<uint16_t>(static_cast<uint8_t>(*texto)) << 8;
    for (uint8_t bit = 0; bit < 8; ++bit) {
      crc = crc & 0x8000 ? (crc << 1) ^ 0x1021 : crc << 1;
    }
  }
  return crc;
}

void responder(Stream& canal, char* linea) {
  char* separador = strrchr(linea, ' ');
  if (separador == nullptr || strlen(separador + 1) != 4) return;
  *separador = '\0';
  char* fin;
  const unsigned long crc = strtoul(separador + 1, &fin, 16);
  if (*fin || crc != crc16(linea)) return;

  const size_t longitud = strlen(linea);
  const bool lectura = longitud == 17 && linea[0] == 'Q';
  const bool orden = longitud == 19 && linea[0] == 'A' &&
      linea[17] == ' ' && (linea[18] == '0' || linea[18] == '1');
  if (!lectura && !orden) return;
  for (uint8_t i = 1; i < 17; ++i) {
    const char c = linea[i];
    if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return;
  }
  if (orden) {
    manual = linea[18] == '1';
    inicioManual = millis();
    digitalWrite(ROJO, manual || caliente);
  }
  linea[17] = '\0';

  char respuesta[560];
  int usados = snprintf(respuesta, sizeof(respuesta), "%s %lu %u %lu", linea + 1,
                       static_cast<unsigned long>(arranque), manual ? 1u : 0u,
                       static_cast<unsigned long>(numero));
  if (lectura) {
    for (uint8_t i = 0; i < cantidad; ++i) {
      const Muestra& m = muestras[(siguiente + CAPACIDAD - cantidad + i) % CAPACIDAD];
      const int escritos = snprintf(respuesta + usados, sizeof(respuesta) - usados,
                                    " %lu:%d", static_cast<unsigned long>(m.numero), m.decimas);
      if (escritos < 0 || static_cast<size_t>(escritos) >= sizeof(respuesta) - usados) break;
      usados += escritos;
    }
  }
  char suma[5];
  snprintf(suma, sizeof(suma), "%04x", static_cast<unsigned>(crc16(respuesta)));
  canal.print(respuesta);
  canal.print(' ');
  canal.println(suma);
}

void recibir(Stream& canal, Entrada& entrada) {
  for (uint8_t i = 0; i < 64 && canal.available(); ++i) {
    const char c = canal.read();
    if (c == '\n') {
      entrada.texto[entrada.longitud] = '\0';
      if (!entrada.descartando) responder(canal, entrada.texto);
      entrada.longitud = 0;
      entrada.descartando = false;
    } else if (c != '\r') {
      if (entrada.longitud < sizeof(entrada.texto) - 1 && !entrada.descartando)
        entrada.texto[entrada.longitud++] = c;
      else
        entrada.descartando = true;
    }
  }
}

void setup() {
  pinMode(AZUL, OUTPUT);
  pinMode(VERDE, OUTPUT);
  pinMode(ROJO, OUTPUT);
  Serial.begin(9600);
  EEPROM.get(0, arranque);
  ++arranque;
  EEPROM.put(0, arranque);
  ultima = millis() - 2000;
}

void loop() {
  const uint32_t ahora = millis();
  if (manual && ahora - inicioManual >= 15000) manual = false;
  if (ahora - ultima >= 2000) {
    ultima = ahora;
    uint16_t total = 0;
    for (uint8_t i = 0; i < 8; ++i) total += analogRead(SENSOR);
    const float mv = total * (REFERENCIA_MV / (8.0 * 1024.0));
    // TMP36: 500 mV at 0 C and 10 mV per C. mV - 500 gives tenths of a degree.
    const int16_t decimas = lroundf(mv - 500.0);
    ++numero;
    if (decimas >= -400 && decimas <= 1250) {
      muestras[siguiente] = {numero, decimas};
      siguiente = (siguiente + 1) % CAPACIDAD;
      if (cantidad < CAPACIDAD) ++cantidad;
    }
    caliente = decimas >= 300 && decimas <= 1250;
    digitalWrite(AZUL, decimas >= -400 && decimas < 200);
    digitalWrite(VERDE, decimas >= 200 && decimas < 300);
  }
  digitalWrite(ROJO, manual || caliente);
  recibir(Serial, usb);
}
