package com.example.temperatura

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.UUID

internal data class LecturaGuardada(
    val id: Long,
    val instante: Long,
    val temperatura: Double,
    val humedad: Double?,
    val simulada: Boolean,
    val suelo: Int? = null
)

internal class HistorialLocal(context: Context, nombre: String = "mediciones.db") :
    SQLiteOpenHelper(context.applicationContext, nombre, null, 3) {

    override fun onConfigure(db: SQLiteDatabase) {
        // Overwrite freed cells and avoid retaining old plaintext in a write-ahead log.
        db.disableWriteAheadLogging()
        db.rawQuery("PRAGMA secure_delete = ON", null).use { check(it.moveToFirst() && it.getInt(0) == 1) }
    }

    override fun onCreate(db: SQLiteDatabase) {
        CifradoHistorial.prepararClaves()
        db.execSQL(
            """
            CREATE TABLE lecturas (
                id INTEGER PRIMARY KEY,
                referencia TEXT NOT NULL UNIQUE,
                contenido BLOB NOT NULL,
                archivada INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        check(oldVersion in 1..2 && newVersion == 3)
        db.execSQL("ALTER TABLE lecturas RENAME TO lecturas_anteriores")
        onCreate(db)
        val extras = if (oldVersion == 2) "id_arduino, archivada" else "NULL, 0"
        db.rawQuery(
            "SELECT instante, temperatura, humedad, simulada, $extras FROM lecturas_anteriores ORDER BY id",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val muestra = Medicion(
                    cursor.getDouble(1), if (cursor.isNull(2)) null else cursor.getDouble(2),
                    cursor.getLong(0), cursor.getString(4)
                )
                insertar(db, muestra, cursor.getInt(3) == 1, cursor.getInt(5) == 1)
            }
        }
        db.execSQL("DROP TABLE lecturas_anteriores")
    }

    suspend fun recientes(): List<LecturaGuardada> = withContext(Dispatchers.IO) {
        consultar(readableDatabase)
    }

    suspend fun guardar(mediciones: List<Medicion>, simulada: Boolean): List<LecturaGuardada> =
        withContext(Dispatchers.IO) {
            require(mediciones.all { it.esValida })
            val db = writableDatabase
            db.beginTransaction()
            try {
                for (medicion in mediciones) insertar(db, medicion, simulada)
                db.execSQL(
                    "DELETE FROM lecturas WHERE id < (SELECT MIN(id) FROM " +
                        "(SELECT id FROM lecturas ORDER BY id DESC LIMIT 200))"
                )
                val resultado = consultar(db)
                db.setTransactionSuccessful()
                resultado
            } finally {
                db.endTransaction()
            }
        }

    private fun referenciaReal(id: String) = codificar(CifradoHistorial.indice(id))

    private fun insertar(db: SQLiteDatabase, medicion: Medicion, simulada: Boolean, archivada: Boolean = false) {
        val referencia = medicion.idArduino?.let(::referenciaReal) ?: UUID.randomUUID().toString()
        if (medicion.idArduino != null && db.rawQuery(
                "SELECT 1 FROM lecturas WHERE referencia = ?", arrayOf(referencia)
            ).use { it.moveToFirst() }) return
        val datos = JSONObject()
            .put("instante", medicion.instante)
            .put("temperatura", medicion.temperatura)
            .put("humedad", medicion.humedad ?: JSONObject.NULL)
            .put("simulada", simulada)
            .put("suelo", medicion.suelo ?: JSONObject.NULL)
            .put("idArduino", medicion.idArduino ?: JSONObject.NULL)
        val valores = ContentValues().apply {
            put("referencia", referencia)
            put("archivada", if (archivada || medicion.idArduino == null) 1 else 0)
            put("contenido", CifradoHistorial.cifrar(datos.toString(), referencia))
        }
        db.insertOrThrow("lecturas", null, valores)
    }

    private fun leer(referencia: String, contenido: ByteArray): JSONObject =
        JSONObject(CifradoHistorial.descifrar(contenido, referencia))

    private fun consultar(db: SQLiteDatabase): List<LecturaGuardada> =
        db.rawQuery("SELECT id, referencia, contenido FROM lecturas ORDER BY id DESC LIMIT 20", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val datos = leer(cursor.getString(1), cursor.getBlob(2))
                    add(LecturaGuardada(
                        cursor.getLong(0), datos.getLong("instante"), datos.getDouble("temperatura"),
                        if (datos.isNull("humedad")) null else datos.getDouble("humedad"),
                        datos.getBoolean("simulada"),
                        if (datos.isNull("suelo")) null else datos.getInt("suelo")
                    ))
                }
            }
        }

    suspend fun pendientes(): Map<String, Int> = withContext(Dispatchers.IO) {
        readableDatabase.rawQuery(
            "SELECT referencia, contenido FROM lecturas WHERE archivada = 0", null
        ).use { cursor ->
            buildMap {
                while (cursor.moveToNext()) {
                    val datos = leer(cursor.getString(0), cursor.getBlob(1))
                    put(datos.getString("idArduino"), Math.round(datos.getDouble("temperatura") * 10).toInt())
                }
            }
        }
    }

    suspend fun loteArchivo(legado: Boolean): JSONObject = withContext(Dispatchers.IO) {
        readableDatabase.rawQuery(
            "SELECT referencia, contenido FROM lecturas WHERE archivada = 0 ORDER BY id", null
        ).use { cursor ->
            JSONObject().apply {
                while (cursor.moveToNext()) {
                    val datos = leer(cursor.getString(0), cursor.getBlob(1))
                    val id = datos.getString("idArduino")
                    if (legado == id.startsWith("G")) continue
                    val decimas = Math.round(datos.getDouble("temperatura") * 10).toInt()
                    if (legado) put(id, decimas)
                    else put(id, org.json.JSONArray().put(decimas)
                        .put(Math.round(datos.getDouble("humedad") * 10).toInt())
                        .put(if (datos.isNull("suelo")) -1 else datos.getInt("suelo")))
                }
            }
        }
    }

    suspend fun confirmarArchivo(ids: Set<String>) = withContext(Dispatchers.IO) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val cambios = ContentValues().apply { put("archivada", 1) }
            for (id in ids) db.update("lecturas", cambios, "referencia = ?", arrayOf(referenciaReal(id)))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        private var instancia: HistorialLocal? = null
        @Synchronized
        fun obtener(context: Context): HistorialLocal =
            instancia ?: HistorialLocal(context).also { instancia = it }
    }
}
