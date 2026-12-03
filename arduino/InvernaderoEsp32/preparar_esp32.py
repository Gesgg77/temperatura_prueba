"""Genera la configuración privada del ESP32. Requiere cryptography."""
import argparse
import getpass
import ipaddress
import json
import secrets
from datetime import datetime, timedelta, timezone
from pathlib import Path

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.x509.oid import NameOID


def generar(ip, wifi, contrasena, carpeta):
    ruta = carpeta / "secretos.h"
    if ruta.exists():
        raise SystemExit("Ya existe secretos.h. Renómbralo si necesitas cambiar la IP o regenerar las claves.")
    privada = ec.generate_private_key(ec.SECP256R1())
    nombre = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "Invernadero ESP32")])
    ahora = datetime.now(timezone.utc)
    certificado = (
        x509.CertificateBuilder().subject_name(nombre).issuer_name(nombre)
        .public_key(privada.public_key()).serial_number(x509.random_serial_number())
        .not_valid_before(ahora - timedelta(minutes=5)).not_valid_after(ahora + timedelta(days=365))
        .add_extension(x509.SubjectAlternativeName([x509.IPAddress(ip)]), critical=False)
        .sign(privada, hashes.SHA256())
    )
    pem = certificado.public_bytes(serialization.Encoding.PEM).decode("ascii")
    llave = privada.private_bytes(
        serialization.Encoding.PEM, serialization.PrivateFormat.TraditionalOpenSSL, serialization.NoEncryption()
    ).decode("ascii")
    lectura, control = secrets.token_hex(32), secrets.token_hex(32)
    # Encode strings bytewise so any UTF-8 Wi-Fi name survives C++ escaping.
    def literal(texto):
        return '"' + "".join(f"\\x{byte:02x}" for byte in texto.encode("utf-8")) + '"'
    with ruta.open("x", encoding="utf-8") as destino:
        destino.write(
            "#pragma once\n"
            f"constexpr char WIFI_RED[] = {literal(wifi)};\n"
            f"constexpr char WIFI_CLAVE[] = {literal(contrasena)};\n"
            f"constexpr char CLAVE_LECTURA[] = {json.dumps(lectura)};\n"
            f"constexpr char CLAVE_CONTROL[] = {json.dumps(control)};\n"
            f'constexpr char CERTIFICADO[] = R"PEM({pem})PEM";\n'
            f'constexpr char CLAVE_TLS[] = R"PEM({llave})PEM";\n'
        )
    return certificado.fingerprint(hashes.SHA256()).hex(), lectura, control


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("ip", type=ipaddress.IPv4Address, help="IPv4 reservada para el ESP32 en el router")
    args = cli.parse_args()
    wifi = input("Nombre de la red Wi-Fi: ")
    contrasena = getpass.getpass("Contraseña Wi-Fi: ")
    if not 1 <= len(wifi.encode("utf-8")) <= 32 or not 8 <= len(contrasena.encode("utf-8")) <= 63:
        cli.error("Revisa el nombre y la contraseña de la red WPA2/WPA3.")
    huella, lectura, control = generar(args.ip, wifi, contrasena, Path(__file__).resolve().parent)
    print("Huella SHA-256:", huella)
    print("Clave de lectura:", lectura)
    print("Clave de control:", control)
