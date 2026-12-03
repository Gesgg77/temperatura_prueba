"""Cifrado del archivo SQLite del puente Windows."""
import ctypes
import hmac
import json
import os
import secrets
import sqlite3
import tempfile
from contextlib import closing
from ctypes import wintypes

from cryptography.hazmat.primitives.ciphers.aead import AESGCM


class Blob(ctypes.Structure):
    _fields_ = [("size", wintypes.DWORD), ("data", ctypes.POINTER(ctypes.c_ubyte))]


def dpapi(datos, proteger):
    """Protege la clave con la cuenta actual de Windows (DPAPI)."""
    origen = (ctypes.c_ubyte * len(datos)).from_buffer_copy(datos)
    entrada = Blob(len(datos), origen)
    salida = Blob()
    crypt = ctypes.WinDLL("crypt32", use_last_error=True)
    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel.LocalFree.argtypes = [ctypes.c_void_p]
    kernel.LocalFree.restype = ctypes.c_void_p
    convertir = crypt.CryptProtectData if proteger else crypt.CryptUnprotectData
    convertir.argtypes = [
        ctypes.POINTER(Blob), ctypes.c_void_p, ctypes.c_void_p, ctypes.c_void_p,
        ctypes.c_void_p, wintypes.DWORD, ctypes.POINTER(Blob)
    ]
    convertir.restype = wintypes.BOOL
    if not convertir(ctypes.byref(entrada), None, None, None, None, 1, ctypes.byref(salida)):
        raise ctypes.WinError(ctypes.get_last_error())
    try:
        return ctypes.string_at(salida.data, salida.size)
    finally:
        kernel.LocalFree(salida.data)


class ArchivoCifrado:
    def __init__(self, directorio):
        self.ruta = directorio / "archivo.sqlite3"
        with closing(sqlite3.connect(self.ruta)) as db:
            db.execute("PRAGMA secure_delete = ON")
            db.execute("PRAGMA journal_mode = DELETE").fetchone()
            db.execute("BEGIN EXCLUSIVE")
            version = db.execute("PRAGMA user_version").fetchone()[0]
            if version not in (0, 1):
                raise ValueError("Versión de archivo desconocida")
            datos = self._clave(directorio / "archivo.clave.dpapi", version == 0)
            self.aes = AESGCM(datos[:32])
            self.indice = datos[32:]
            if version == 1:
                prueba = db.execute("SELECT contenido FROM verificador_clave").fetchone()
                if prueba is None or self.aes.decrypt(prueba[0][:12], prueba[0][12:], b"clave-v1") != b"archivo":
                    raise ValueError("Clave incompatible con el archivo")
            else:
                existe = db.execute(
                    "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'lecturas'"
                ).fetchone()
                if existe:
                    db.execute("ALTER TABLE lecturas RENAME TO lecturas_anteriores")
                db.execute("CREATE TABLE lecturas (referencia BLOB PRIMARY KEY NOT NULL, contenido BLOB NOT NULL)")
                db.execute("CREATE TABLE verificador_clave (contenido BLOB NOT NULL)")
                db.execute("INSERT INTO verificador_clave VALUES (?)", (self._cifrar(b"archivo", b"clave-v1"),))
                if existe:
                    anteriores = db.execute("SELECT id, decimas FROM lecturas_anteriores ORDER BY rowid")
                    db.executemany("INSERT INTO lecturas VALUES (?, ?)", (
                        self._registro(identificador, valor) for identificador, valor in anteriores
                    ))
                    db.execute("DROP TABLE lecturas_anteriores")
                db.execute("PRAGMA user_version = 1")
            db.commit()

    @staticmethod
    def _clave(ruta, crear):
        if not ruta.exists() and crear:
            protegido = dpapi(secrets.token_bytes(64), True)
            with tempfile.NamedTemporaryFile(dir=ruta.parent, delete=False) as temporal:
                temporal.write(protegido)
                temporal.flush()
                os.fsync(temporal.fileno())
            try:
                os.replace(temporal.name, ruta)
            finally:
                if os.path.exists(temporal.name):
                    os.unlink(temporal.name)
        datos = dpapi(ruta.read_bytes(), False)
        if len(datos) != 64:
            raise ValueError("Clave de archivo inválida")
        return datos

    def _cifrar(self, datos, contexto):
        nonce = secrets.token_bytes(12)
        return nonce + self.aes.encrypt(nonce, datos, contexto)

    def _registro(self, identificador, valor):
        referencia = hmac.digest(self.indice, identificador.encode("ascii"), "sha256")
        lectura = {"id": identificador, "decimas": valor}
        if isinstance(valor, list):
            lectura.update(decimas=valor[0], humedadAireDecimas=valor[1], humedadSuelo=valor[2])
        datos = json.dumps(lectura).encode("ascii")
        return referencia, self._cifrar(datos, referencia)

    def guardar(self, filas):
        with closing(sqlite3.connect(self.ruta, timeout=2)) as db, db:
            db.execute("PRAGMA secure_delete = ON")
            db.executemany("INSERT OR IGNORE INTO lecturas VALUES (?, ?)", (
                self._registro(identificador, valor) for identificador, valor in filas.items()
            ))
            db.execute("DELETE FROM lecturas WHERE rowid NOT IN "
                       "(SELECT rowid FROM lecturas ORDER BY rowid DESC LIMIT 5000)")
