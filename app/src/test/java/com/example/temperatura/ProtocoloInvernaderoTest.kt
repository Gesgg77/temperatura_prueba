package com.example.temperatura

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ProtocoloInvernaderoTest {
    @Test
    fun recibeLasTresMedicionesYConfirmaUnaOrdenDeRiego() = runBlocking {
        val dispositivo = object : ArduinoSerie() {
            override val permiteControl = true

            override suspend fun intercambio(trama: String): String {
                val id = trama.substring(1, 17)
                val cuerpo = when (trama.first()) {
                    'Q' -> "G $id 3 0 0 15 14:245:713:-1 15:253:720:28"
                    'P' -> "G $id 3 0 1 15"
                    else -> error("Orden inesperada")
                }
                return "$cuerpo ${crc16(cuerpo).toString(16).padStart(4, '0')}"
            }
        }
        val estado = dispositivo.estados.first { it.conexion == Conexion.CONECTADA }
        val muestra = checkNotNull(estado.medicion)
        assertEquals("G3:15", muestra.idArduino)
        assertEquals(25.3, muestra.temperatura, 0.0)
        assertEquals(72.0, checkNotNull(muestra.humedad), 0.0)
        assertEquals(28, muestra.suelo)
        assertEquals(2, estado.recuperadas.size)
        assertEquals(EstadoActuador.ACTIVADO, dispositivo.solicitarRiego(true))
    }
}
