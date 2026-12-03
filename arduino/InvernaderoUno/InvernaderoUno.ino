#include <Arduino.h>
#include <DHT.h>
#include <EEPROM.h>
#include <SoftwareSerial.h>
#include <Wire.h>
#include <hd44780.h>
#include <hd44780ioClass/hd44780_I2Cexp.h>

constexpr uint8_t AZUL=4, VERDE=3, ROJO=2, BUZZER=6, FAN=7, BOMBA=10;
constexpr uint8_t CAPACIDAD=30;
constexpr bool HABILITAR_MOTORES=false; // Enable only after checking driver and motor ratings.
constexpr uint8_t ENCENDIDO=HIGH, APAGADO=LOW; // Check real driver polarity.
constexpr int SUELO_SECO=800, SUELO_HUMEDO=350; // Illustrative endpoints; calibrate first.
constexpr bool SUELO_CALIBRADO=false;
SoftwareSerial enlace(8,9); // RX, TX
constexpr uint8_t DHT_DATA = 12;
DHT dht(DHT_DATA, DHT11);
hd44780_I2Cexp pantalla;
bool pantallaLista, aireValido, sueloValido, ventilador, bomba, pulsoFan;
uint32_t arranque, secuencia, ultima, inicioFan, inicioBomba, ultimoRiego;
int temperatura, humedad, suelo;
struct Muestra { uint32_t secuencia; int16_t temperatura, humedad, suelo; };
Muestra bufer[CAPACIDAD];
uint8_t cantidad, siguiente;
char entrada[42];
uint8_t longitud;
bool descartar;

uint16_t crc16(const char* texto) {
  uint16_t crc=0xffff;
  for (; *texto; ++texto) {
    crc ^= uint16_t(uint8_t(*texto)) << 8;
    for (uint8_t i=0;i<8;++i)
      crc = crc & 0x8000 ? (crc << 1) ^ 0x1021 : crc << 1;
  }
  return crc;
}

void salidas(uint32_t ahora) {
  if (ahora-inicioFan >= 15000UL || !aireValido) pulsoFan=false;
  if (ahora-inicioBomba >= 3000UL || !sueloValido) bomba=false;
  ventilador = HABILITAR_MOTORES && aireValido && (temperatura>=300 || pulsoFan);
  digitalWrite(FAN, ventilador ? ENCENDIDO : APAGADO);
  digitalWrite(BOMBA, bomba ? ENCENDIDO : APAGADO);
  digitalWrite(AZUL, aireValido && temperatura<200);
  digitalWrite(VERDE, aireValido && temperatura>=200 && temperatura<300);
  digitalWrite(ROJO, aireValido && temperatura>=300);
  digitalWrite(BUZZER, (aireValido && temperatura>=300) || (sueloValido && suelo<=30));
}

void muestrear() {
  const float t=dht.readTemperature();
  const float h=dht.readHumidity();
  aireValido = isfinite(t) && isfinite(h) && t>=0 && t<=50 && h>=0 && h<=100;
  const int crudo=analogRead(A0);
  sueloValido = SUELO_CALIBRADO && crudo>5 && crudo<1018 && SUELO_SECO!=SUELO_HUMEDO;
  suelo = sueloValido ? constrain(map(crudo,SUELO_SECO,SUELO_HUMEDO,0,100),0,100) : -1;
  ++secuencia;
  Serial.print(F("Suelo ADC=")); Serial.print(crudo);
  if (aireValido) {
    temperatura=lroundf(t*10);
    humedad=lroundf(h*10);
    bufer[siguiente]={secuencia,int16_t(temperatura),int16_t(humedad),int16_t(suelo)};
    siguiente=(siguiente+1)%CAPACIDAD;
    if (cantidad<CAPACIDAD) ++cantidad;
    Serial.print(F(" Aire C=")); Serial.print(t);
    Serial.print(F(" HR=")); Serial.println(h);
  } else Serial.println(F(" Error DHT11"));
  if (!pantallaLista) return;
  pantalla.setCursor(0, 0);
  if (!aireValido) {
    pantalla.print(F("Error DHT11     "));
    pantalla.setCursor(0, 1);
    pantalla.print(F("Sin lectura     "));
    return;
  }

  char linea[17];
  snprintf_P(linea, sizeof(linea), PSTR("Temp: %2d.%d C    "), temperatura / 10, temperatura % 10);
  pantalla.print(linea);
  pantalla.setCursor(0, 1);
  snprintf_P(linea, sizeof(linea), PSTR("HR: %3d.%d %%     "), humedad / 10, humedad % 10);
  pantalla.print(linea);
}

void responder() {
  char* corte=strrchr(entrada,' ');
  if (!corte || strlen(corte+1)!=4) return;
  *corte=0;
  char* fin;
  const unsigned long suma=strtoul(corte+1,&fin,16);
  if (*fin || suma!=crc16(entrada)) return;
  const char tipo=entrada[0];
  const size_t n=strlen(entrada);
  const bool consulta=tipo=='Q' && n==17;
  if (!consulta && !((tipo=='A'||tipo=='P') && n==19 && entrada[17]==' ' &&
                      (entrada[18]=='0'||entrada[18]=='1'))) return;
  for(uint8_t i=1;i<=16;++i)
    if (!isxdigit(entrada[i]) || (entrada[i]>='A' && entrada[i]<='F')) return;
  const bool activar=entrada[18]=='1';
  const uint32_t ahora=millis();
  if (tipo=='A') {
    pulsoFan=activar && HABILITAR_MOTORES && aireValido;
    inicioFan=ahora;
  }
  if (tipo=='P') {
    if (!activar) bomba=false;
    else if (HABILITAR_MOTORES && sueloValido && suelo<=30 && !bomba && ahora-ultimoRiego>=60000UL) {
      bomba=true;
      inicioBomba=ultimoRiego=ahora;
    }
  }
  salidas(ahora);
  entrada[17]=0;
  // Envía la respuesta por partes para limitar el uso de SRAM.
  char parte[72];
  uint16_t crc=0xffff;
  auto emitir=[&](const char* texto) {
    for (const char* p=texto; *p; ++p) {
      crc ^= uint16_t(uint8_t(*p)) << 8;
      for (uint8_t i=0;i<8;++i)
        crc = crc & 0x8000 ? (crc << 1) ^ 0x1021 : crc << 1;
    }
    enlace.print(texto);
    salidas(millis());
  };
  snprintf(parte,sizeof(parte),"G %s %lu %u %u %lu", entrada+1,
           static_cast<unsigned long>(arranque),unsigned(ventilador),unsigned(bomba),
           static_cast<unsigned long>(secuencia));
  emitir(parte);
  if (consulta) {
    for(uint8_t i=0;i<cantidad;++i) {
      const Muestra& m=bufer[(siguiente+CAPACIDAD-cantidad+i)%CAPACIDAD];
      snprintf(parte,sizeof(parte)," %lu:%d:%d:%d",static_cast<unsigned long>(m.secuencia),
               m.temperatura,m.humedad,m.suelo);
      emitir(parte);
    }
  }
  snprintf(parte,sizeof(parte)," %04x",unsigned(crc));
  enlace.println(parte);
}

void setup() {
  digitalWrite(FAN, APAGADO);
  digitalWrite(BOMBA, APAGADO);
  const uint8_t salidas[] = {AZUL,VERDE,ROJO,BUZZER,FAN,BOMBA};
  for (uint8_t pin : salidas) pinMode(pin,OUTPUT);
  Serial.begin(9600);
  enlace.begin(9600);
  EEPROM.get(8,arranque);
  EEPROM.put(8,++arranque);
  dht.begin();
  const int estadoPantalla = pantalla.begin(16, 2);
  pantallaLista = estadoPantalla == 0;
  if (pantallaLista) {
    pantalla.print(F("Invernadero"));
    pantalla.setCursor(0, 1);
    pantalla.print(F("Leyendo aire..."));
  } else {
    Serial.print(F("No se pudo iniciar la LCD. Codigo "));
    Serial.println(estadoPantalla);
  }
  ultimoRiego=millis()-60000UL;
}

void loop() {
  const uint32_t ahora=millis();
  salidas(ahora);
  if (ahora-ultima >=2000UL) { ultima=ahora; muestrear(); }
  while (enlace.available()) {
    const char c=enlace.read();
    if (c=='\n') {
      entrada[longitud]=0;
      if (!descartar) responder();
      longitud=0;
      descartar=false;
    } else if (c!='\r') {
      if (!descartar && longitud<sizeof(entrada)-1) entrada[longitud++]=c;
      else descartar=true;
    }
  }
}
