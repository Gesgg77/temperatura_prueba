package com.example.temperatura

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistorialCifradoTest {
    @Test
    fun migraHistorialV2YCifraLasLecturasSinPerderLaCola() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val nombre = "historial-prueba-${UUID.randomUUID()}.db"
        val identificador = "2048:321"
        try {
            context.openOrCreateDatabase(nombre, Context.MODE_PRIVATE, null).use { anterior ->
                anterior.execSQL(
                    "CREATE TABLE lecturas (id INTEGER PRIMARY KEY, instante INTEGER, temperatura REAL, " +
                        "humedad REAL, simulada INTEGER, id_arduino TEXT, archivada INTEGER)"
                )
                anterior.execSQL("INSERT INTO lecturas VALUES (1, 1000, 25.7, NULL, 0, ?, 0)", arrayOf(identificador))
                anterior.version = 2
            }
            HistorialLocal(context, nombre).use { historial ->
                assertEquals(25.7, historial.recientes().single().temperatura, 0.0)
                assertEquals(mapOf(identificador to 257), historial.pendientes())
                historial.guardar(listOf(Medicion(25.7, null, 1000, identificador)), simulada = false)
                assertEquals(1, historial.recientes().size)
                historial.confirmarArchivo(setOf(identificador))
                assertTrue(historial.pendientes().isEmpty())
            }
            SQLiteDatabase.openDatabase(
                context.getDatabasePath(nombre).path, null, SQLiteDatabase.OPEN_READONLY
            ).use { db ->
                db.rawQuery("SELECT referencia, contenido FROM lecturas", null).use {
                    assertTrue(it.moveToFirst())
                    assertEquals(44, it.getString(0).length)
                    assertFalse(it.getBlob(1).toString(Charsets.ISO_8859_1).contains(identificador))
                }
            }
        } finally {
            context.deleteDatabase(nombre)
        }
        Unit
    }
}
