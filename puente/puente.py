import argparse
import binascii
import hmac
import ipaddress
import json
import re
import secrets
import sqlite3
import ssl
import threading
import time
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

CONFIG = Path(__file__).resolve().parent / ".local"
FRAME = re.compile(rb"(?:Q[a-f0-9]{16}|A[a-f0-9]{16} [01]) [a-f0-9]{4}\n")
READING_ID = re.compile(r"G?[0-9]{1,10}:[0-9]{1,10}")


def provision(address):
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.x509.oid import NameOID

    CONFIG.mkdir(exist_ok=True)
    cert_path = CONFIG / "cert.pem"
    key_path = CONFIG / "key.pem"
    if not cert_path.exists() and not key_path.exists():
        key = ec.generate_private_key(ec.SECP256R1())
        name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "Puente Temperatura")])
        now = datetime.now(timezone.utc)
        cert = (
            x509.CertificateBuilder().subject_name(name).issuer_name(name)
            .public_key(key.public_key()).serial_number(x509.random_serial_number())
            .not_valid_before(now - timedelta(minutes=5)).not_valid_after(now + timedelta(days=365))
            .add_extension(x509.SubjectAlternativeName([x509.IPAddress(address)]), critical=False)
            .sign(key, hashes.SHA256())
        )
        key_path.write_bytes(key.private_bytes(
            serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()
        ))
        cert_path.write_bytes(cert.public_bytes(serialization.Encoding.PEM))
    cert = x509.load_pem_x509_certificate(cert_path.read_bytes())
    addresses = cert.extensions.get_extension_for_class(x509.SubjectAlternativeName)
    if address not in addresses.value.get_values_for_type(x509.IPAddress):
        raise SystemExit("La IP cambió. Renombra .local para generar otro certificado y claves.")
    if not key_path.exists():
        raise SystemExit("Falta key.pem. Renombra .local para generar un certificado nuevo.")
    for role in ("lectura", "control"):
        path = CONFIG / (role + ".token")
        if not path.exists():
            path.write_text(secrets.token_hex(32), encoding="ascii")
    print("Huella SHA-256:", cert.fingerprint(hashes.SHA256()).hex())
    print("Claves de lectura y control en los archivos .token de", CONFIG)


class Arduino:
    def __init__(self, port):
        self.port = port
        self.link = None
        self.lock = threading.Lock()

    def exchange(self, frame):
        import serial
        with self.lock:
            try:
                if self.link is None or not self.link.is_open:
                    self.link = serial.Serial(self.port, 9600, timeout=0.15, write_timeout=0.5)
                    time.sleep(1.8)  # The UNO can reboot when the port opens.
                self.link.reset_input_buffer()
                self.link.write(frame)
                expected = frame[1:17] + b" "
                deadline = time.monotonic() + 1.1
                reply = bytearray()
                while time.monotonic() < deadline:
                    reply.extend(self.link.read_until(b"\n", 640 - len(reply)))
                    if len(reply) >= 640:
                        break
                    if reply.endswith(b"\n"):
                        if reply.startswith(expected):
                            return bytes(reply)
                        reply.clear()
                raise OSError("Sin respuesta serie")
            except (OSError, serial.SerialException):
                if self.link is not None:
                    self.link.close()
                    self.link = None
                raise


def lectura_valida(identificador, valor):
    if not READING_ID.fullmatch(identificador):
        return False
    if not identificador.startswith("G"):
        return type(valor) is int and -400 <= valor <= 1250
    return (isinstance(valor, list) and len(valor) == 3 and all(type(n) is int for n in valor)
            and 0 <= valor[0] <= 500 and 0 <= valor[1] <= 1000 and -1 <= valor[2] <= 100)


def serve(address, port, com):
    control = (CONFIG / "control.token").read_text(encoding="ascii").strip().encode()
    read = (CONFIG / "lectura.token").read_text(encoding="ascii").strip().encode()
    arduino = Arduino(com) if com else None
    from archivo_cifrado import ArchivoCifrado

    archivo = ArchivoCifrado(CONFIG)
    # Only one serial operation enters at a time. Excess requests get 503.
    serial_slot = threading.BoundedSemaphore(1)

    class Handler(BaseHTTPRequestHandler):
        def setup(self):
            super().setup()
            self.connection.settimeout(5)

        def log_message(self, *_):
            pass

        def finish_with(self, status, body=b""):
            self.send_response(status)
            self.send_header("Content-Type", "text/plain; charset=us-ascii")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(body)

        def do_POST(self):
            supplied = self.headers.get("Authorization", "").encode("utf-8")
            can_control = hmac.compare_digest(supplied, b"Bearer " + control)
            can_read = hmac.compare_digest(supplied, b"Bearer " + read)
            if not (can_control or can_read):
                return self.finish_with(401)
            if self.path not in ("/serie", "/archivo"):
                return self.finish_with(404)
            lengths = self.headers.get_all("Content-Length", [])
            if (len(lengths) != 1 or not re.fullmatch(r"[0-9]{1,5}", lengths[0])
                    or self.headers.get("Transfer-Encoding")):
                return self.finish_with(400)
            size = int(lengths[0])
            if not 0 < size <= (42 if self.path == "/serie" else 16384):
                return self.finish_with(400)
            data = self.rfile.read(size)
            if self.path == "/archivo":
                if not can_control:
                    return self.finish_with(403)
                try:
                    rows = json.loads(data)
                    if not isinstance(rows, dict) or len(rows) > 200 or any(
                        not lectura_valida(k, v)
                        for k, v in rows.items()
                    ):
                        return self.finish_with(400)
                    archivo.guardar(rows)
                    return self.finish_with(204)
                except (UnicodeError, ValueError, RecursionError):
                    return self.finish_with(400)
                except sqlite3.Error:
                    return self.finish_with(503)
            if arduino is None:
                return self.finish_with(404)
            if not FRAME.fullmatch(data):
                return self.finish_with(400)
            payload, checksum = data.rstrip(b"\n").rsplit(b" ", 1)
            if binascii.crc_hqx(payload, 0xFFFF) != int(checksum, 16):
                return self.finish_with(400)
            if payload.startswith(b"A") and not can_control:
                return self.finish_with(403)
            if not serial_slot.acquire(blocking=False):
                return self.finish_with(503)
            try:
                response = arduino.exchange(data)
            except OSError:
                return self.finish_with(503)
            finally:
                serial_slot.release()
            self.finish_with(200, response)

    tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    tls.minimum_version = ssl.TLSVersion.TLSv1_2
    tls.load_cert_chain(CONFIG / "cert.pem", CONFIG / "key.pem")

    class Server(ThreadingHTTPServer):
        workers = threading.BoundedSemaphore(8)

        def process_request(self, sock, addr):
            if not self.workers.acquire(blocking=False):
                self.shutdown_request(sock)
                return
            try:
                super().process_request(sock, addr)
            except Exception:
                self.workers.release()
                raise

        def process_request_thread(self, sock, addr):
            try:
                super().process_request_thread(sock, addr)
            finally:
                self.workers.release()

        # Handshake in the worker, with a timeout, so one client cannot block accepts.
        def finish_request(self, sock, addr):
            sock.settimeout(5)
            try:
                with tls.wrap_socket(sock, server_side=True) as secure:
                    super().finish_request(secure, addr)
            except OSError:
                pass

    with Server((str(address), port), Handler) as server:
        print(f"Puente disponible en https://{address}:{port}, Arduino en {com}")
        server.serve_forever()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Puente local HTTPS a USB serie para un UNO")
    parser.add_argument("ip", type=ipaddress.IPv4Address)
    modo = parser.add_mutually_exclusive_group()
    modo.add_argument("--com")
    modo.add_argument("--solo-archivo", action="store_true")
    parser.add_argument("--puerto", type=int, default=8443)
    args = parser.parse_args()
    if args.ip.is_unspecified or args.ip.is_multicast or args.ip.is_global:
        parser.error("Usa la dirección IPv4 local del PC")
    provision(args.ip)
    if args.com or args.solo_archivo:
        serve(args.ip, args.puerto, args.com)
