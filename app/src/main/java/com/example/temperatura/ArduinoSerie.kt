package com.example.temperatura

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Proxy
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal fun crc16(texto: String): Int {
    var crc = 0xffff
    for (caracter in texto) {
        crc = crc xor (caracter.code shl 8)
        repeat(8) {
            crc = ((crc shl 1) xor (if (crc and 0x8000 != 0) 0x1021 else 0)) and 0xffff
        }
    }
    return crc
}

private fun InputStream.leerTrama(): String {
    val salida = ByteArrayOutputStream()
    repeat(900) {
        val byte = read()
        if (byte == 10) return salida.toString("US-ASCII").trimEnd('\r')
        require(byte in 32..126 || byte == 13)
        salida.write(byte)
    }
    error("Trama demasiado larga")
}

internal abstract class ArduinoSerie : DispositivoIoT {
    protected abstract suspend fun intercambio(trama: String): String?
    open val permiteControl = false
    private val turno = Mutex()

    private suspend fun solicitar(activar: Boolean? = null, comando: Char = 'A'): EstadoIoT? = turno.withLock {
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        val peticion = if (activar == null) "Q$id" else "$comando$id ${if (activar) 1 else 0}"
        val respuesta = intercambio("$peticion ${crc16(peticion).toString(16).padStart(4, '0')}\n")
            ?: return@withLock null
        val cuerpo = respuesta.substringBeforeLast(' ')
        require(respuesta.substringAfterLast(' ').toIntOrNull(16) == crc16(cuerpo))
        val partes = cuerpo.split(' ')
        val invernadero = partes.first() == "G"
        val campos = if (invernadero) partes.drop(1) else partes
        val indiceSecuencia = if (invernadero) 4 else 3
        require(campos.size in (indiceSecuencia + 1)..(indiceSecuencia + 31) && campos[0] == id)
        val arranque = campos[1].toUInt()
        fun salida(valor: String) = when (valor) {
            "0" -> EstadoActuador.DESACTIVADO
            "1" -> EstadoActuador.ACTIVADO
            else -> error("Estado inválido")
        }
        val secuenciaActual = campos[indiceSecuencia].toUInt()
        val ahora = System.currentTimeMillis()
        var anterior = 0u
        val lecturas = campos.drop(indiceSecuencia + 1).map { registro ->
            val valores = registro.split(':')
            require(valores.size == if (invernadero) 4 else 2)
            val numero = valores[0].toUInt()
            val decimas = valores[1].toInt()
            require(numero in 1u..secuenciaActual && numero > anterior && decimas in -400..1250)
            anterior = numero
            val humedad = if (invernadero) valores[2].toInt().also { require(it in 0..1000) } / 10.0 else null
            val suelo = if (invernadero) valores[3].toInt().also { require(it in -1..100) }.takeIf { it >= 0 } else null
            val prefijo = if (invernadero) "G" else ""
            Medicion(decimas / 10.0, humedad, ahora - (secuenciaActual - numero).toLong() * 2000,
                "$prefijo$arranque:$numero", suelo)
        }
        val vigente = lecturas.lastOrNull().takeIf { anterior == secuenciaActual }
        return@withLock EstadoIoT(Conexion.CONECTADA, vigente, salida(campos[2]), lecturas,
            if (invernadero) salida(campos[3]) else null)
    }

    override val estados = flow {
        emit(EstadoIoT(Conexion.CONECTANDO))
        var espera = 2000L
        while (true) {
            val estado = try {
                solicitar()
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            if (estado == null) {
                emit(EstadoIoT(Conexion.DESCONECTADA))
                delay(espera)
                espera = (espera * 2).coerceAtMost(16_000L)
            } else {
                emit(estado)
                espera = 2000
                delay(3000)
            }
        }
    }

    override suspend fun solicitarActivacion(activar: Boolean): EstadoActuador? {
        check(permiteControl)
        return solicitar(activar)?.actuador
    }

    suspend fun solicitarRiego(activar: Boolean): EstadoActuador? {
        check(permiteControl)
        return solicitar(activar, 'P')?.bomba
    }
}

internal class ArduinoWifi(ip: String, huella: String, private val clave: String, control: Boolean, val usaArchivoPc: Boolean = true, private val destinoArchivo: ArduinoWifi? = null) : ArduinoSerie() {
    override val permiteControl = control

    init {
        require(ip.split('.').let { partes ->
            partes.size == 4 && partes.all { parte -> parte.toIntOrNull()?.let { it in 0..255 && parte == it.toString() } == true }
        })
        require(huella.matches(Regex("[a-f0-9]{64}")) && clave.matches(Regex("[a-f0-9]{64}")))
    }

    private val base = "https://$ip:8443"
    private val ssl = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf<X509TrustManager>(object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
                throw CertificateException("Certificado de cliente inesperado")
            }

            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                val certificado = chain.firstOrNull() ?: throw CertificateException("Falta certificado")
                certificado.checkValidity()
                val digest = MessageDigest.getInstance("SHA-256").digest(certificado.encoded)
                val esperado = huella.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
                if (!MessageDigest.isEqual(digest, esperado)) throw CertificateException("Huella incorrecta")
            }
        }), null)
    }.socketFactory

    private suspend fun <T> enviar(ruta: String, datos: String, leer: (HttpsURLConnection) -> T): T =
        withContext(Dispatchers.IO) {
            val conexion = URL(base + ruta).openConnection(Proxy.NO_PROXY) as HttpsURLConnection
            try {
                conexion.sslSocketFactory = ssl
                conexion.instanceFollowRedirects = false
                conexion.connectTimeout = 1900
                conexion.readTimeout = 3300
                conexion.requestMethod = "POST"
                conexion.doOutput = true
                conexion.setRequestProperty("Authorization", "Bearer $clave")
                val contenido = datos.toByteArray(Charsets.US_ASCII)
                conexion.setFixedLengthStreamingMode(contenido.size)
                conexion.outputStream.use { it.write(contenido) }
                leer(conexion)
            } finally {
                conexion.disconnect()
            }
        }

    override suspend fun intercambio(trama: String): String? =
        enviar("/serie", trama) { conexion ->
            if (conexion.responseCode == 200) conexion.inputStream.use { it.leerTrama() } else null
        }

    val archivoExternoDisponible get() = usaArchivoPc || destinoArchivo != null

    suspend fun archivar(lecturas: JSONObject): Boolean =
        (destinoArchivo ?: this).enviar("/archivo", lecturas.toString()) { it.responseCode == 204 }
}
