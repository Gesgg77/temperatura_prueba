#include <Arduino.h>
#include <WiFi.h>
#include <esp_https_server.h>
#include "secretos.h"

HardwareSerial enlace(2);
httpd_handle_t servidor=nullptr;

bool coincide(const char* recibido, const char* clave) {
  if (strlen(recibido)!=71) return false;
  unsigned char diferencia=0;
  const char prefijo[]="Bearer ";
  for(size_t i=0;i<7;++i) diferencia |= recibido[i]^prefijo[i];
  for(size_t i=0;i<64;++i) diferencia |= recibido[i+7]^clave[i];
  return diferencia==0;
}

bool hexMinuscula(char c) { return (c>='0'&&c<='9') || (c>='a'&&c<='f'); }

esp_err_t serie(httpd_req_t* req) {
  char autorizacion[72]={};
  if (httpd_req_get_hdr_value_str(req,"Authorization",autorizacion,sizeof(autorizacion))!=ESP_OK)
    return httpd_resp_send_err(req,HTTPD_401_UNAUTHORIZED,"Credenciales");
  const bool control=coincide(autorizacion,CLAVE_CONTROL);
  if (!control && !coincide(autorizacion,CLAVE_LECTURA))
    return httpd_resp_send_err(req,HTTPD_401_UNAUTHORIZED,"Credenciales");
  const size_t n=req->content_len;
  if (n!=23 && n!=25) return httpd_resp_send_err(req,HTTPD_400_BAD_REQUEST,"Trama");
  char peticion[26]={};
  size_t leidos=0;
  while(leidos<n) {
    const int cantidad=httpd_req_recv(req,peticion+leidos,n-leidos);
    if (cantidad<=0) return ESP_FAIL;
    leidos+=cantidad;
  }
  const bool consulta=peticion[0]=='Q' && n==23;
  const bool orden=(peticion[0]=='A'||peticion[0]=='P') && n==25 && peticion[17]==' ' &&
                   (peticion[18]=='0'||peticion[18]=='1');
  if ((!consulta && !orden) || peticion[n-6]!=' ' || peticion[n-1]!='\n')
    return httpd_resp_send_err(req,HTTPD_400_BAD_REQUEST,"Trama");
  for (size_t i=1;i<17;++i)
    if (!hexMinuscula(peticion[i])) return httpd_resp_send_err(req,HTTPD_400_BAD_REQUEST,"Identificador");
  for (size_t i=n-5;i<n-1;++i)
    if (!hexMinuscula(peticion[i])) return httpd_resp_send_err(req,HTTPD_400_BAD_REQUEST,"CRC");
  if (orden && !control) return httpd_resp_send_err(req,HTTPD_403_FORBIDDEN,"Solo lectura");

  while(enlace.available()) enlace.read();
  enlace.write(reinterpret_cast<const uint8_t*>(peticion),n);
  char respuesta[900];
  size_t usados=0;
  const uint32_t inicio=millis();
  while (millis()-inicio<2300UL) {
    if (!enlace.available()) { delay(2); continue; }
    const int c=enlace.read();
    if (usados==sizeof(respuesta)) break;
    respuesta[usados++]=c;
    if (c!='\n') continue;
    if (usados>20 && respuesta[0]=='G' && respuesta[1]==' ' &&
        memcmp(respuesta+2,peticion+1,16)==0 && respuesta[18]==' ') {
      httpd_resp_set_type(req,"text/plain");
      httpd_resp_set_hdr(req,"Cache-Control","no-store");
      return httpd_resp_send(req,respuesta,usados);
    }
    usados=0;
  }
  httpd_resp_set_status(req,"503 Service Unavailable");
  return httpd_resp_sendstr(req,"Sin respuesta del Uno");
}

void iniciarServidor() {
  httpd_ssl_config_t config=HTTPD_SSL_CONFIG_DEFAULT();
  config.port_secure=8443;
  config.httpd.max_open_sockets=3;
  config.httpd.recv_wait_timeout=3;
  config.httpd.send_wait_timeout=3;
  config.servercert=reinterpret_cast<const uint8_t*>(CERTIFICADO);
  config.servercert_len=sizeof(CERTIFICADO);
  config.prvtkey_pem=reinterpret_cast<const uint8_t*>(CLAVE_TLS);
  config.prvtkey_len=sizeof(CLAVE_TLS);
  httpd_uri_t ruta={};
  ruta.uri="/serie";
  ruta.method=HTTP_POST;
  ruta.handler=serie;
  if (httpd_ssl_start(&servidor,&config)==ESP_OK) {
    if (httpd_register_uri_handler(servidor,&ruta)==ESP_OK) {
      Serial.print(F("HTTPS en ")); Serial.println(WiFi.localIP());
      return;
    }
    httpd_ssl_stop(servidor);
  }
  servidor=nullptr;
  Serial.println(F("Error al iniciar HTTPS"));
}

void setup() {
  static_assert(sizeof(CLAVE_LECTURA)==65 && sizeof(CLAVE_CONTROL)==65,"Claves invalidas");
  Serial.begin(115200);
  enlace.setRxBufferSize(1024);
  enlace.begin(9600,SERIAL_8N1,16,17);
  WiFi.mode(WIFI_STA);
  WiFi.setAutoReconnect(true);
  WiFi.begin(WIFI_RED,WIFI_CLAVE);
}

void loop() {
  static uint32_t intento=millis()-5000UL;
  if (WiFi.status()==WL_CONNECTED && !servidor && millis()-intento>=5000UL) {
    intento=millis();
    iniciarServidor();
  }
  delay(100);
}
