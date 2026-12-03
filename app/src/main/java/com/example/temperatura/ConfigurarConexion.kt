package com.example.temperatura

import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import java.util.Locale

@Composable
internal fun ConfigurarConexion(
    administrador: Boolean,
    conectado: Boolean,
    esperando: Boolean,
    seleccionar: (DispositivoIoT?) -> Unit
) {
    val context = LocalContext.current
    var modo by remember { mutableStateOf("") }
    var esp32 by remember { mutableStateOf(true) }
    var ip by remember { mutableStateOf("") }
    var huella by remember { mutableStateOf("") }
    var clave by remember { mutableStateOf("") }
    var mensaje by remember { mutableStateOf<String?>(null) }

    var archivar by remember { mutableStateOf(false) }
    var ipArchivo by remember { mutableStateOf("") }
    var huellaArchivo by remember { mutableStateOf("") }
    var claveArchivo by remember { mutableStateOf("") }

    val permisoRed = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        mensaje = if (it) null else "Permiso de red local denegado."
    }

    if (conectado) {
        OutlinedButton(onClick = { seleccionar(null) }, enabled = !esperando) { Text("Cambiar conexión") }
        return
    }
    OutlinedButton(onClick = {
        modo = "wifi"; esp32 = true; clave = ""; mensaje = null
    }) { Text("Invernadero · ESP32") }
    OutlinedButton(onClick = {
        modo = "wifi"; esp32 = false; clave = ""; mensaje = null
    }) { Text("Prueba anterior · Puente PC") }
    OutlinedButton(onClick = { clave = ""; seleccionar(DispositivoSimulado()) }) { Text("Probar simulación") }

    if (modo == "wifi") {
        OutlinedTextField(
            ip, { ip = it.take(15) }, label = { Text(if (esp32) "IPv4 del ESP32" else "IPv4 del PC") },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            huella, { huella = it.take(95) }, label = { Text("Huella SHA-256 del certificado") },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            clave, { clave = it.take(70) },
            label = { Text(if (administrador) "Clave de control del puente" else "Clave de lectura del puente") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
        )
        if (esp32 && administrador) {
            OutlinedButton(onClick = { archivar = !archivar; claveArchivo = "" }) {
                Text(if (archivar) "Quitar archivo externo" else "Agregar archivo externo en PC")
            }
            if (archivar) {
                OutlinedTextField(ipArchivo, { ipArchivo = it.take(15) },
                    label = { Text("IPv4 del archivo del PC") }, singleLine = true)
                OutlinedTextField(huellaArchivo, { huellaArchivo = it.take(95) },
                    label = { Text("Huella del certificado del PC") }, singleLine = true)
                OutlinedTextField(claveArchivo, { claveArchivo = it.take(70) },
                    label = { Text("Clave de control del archivo") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation())
            }
        }
        Button(onClick = {
            val permiso = "android.permission.ACCESS_LOCAL_NETWORK"
            if (Build.VERSION.SDK_INT >= 37 && context.checkSelfPermission(permiso) != PackageManager.PERMISSION_GRANTED) {
                permisoRed.launch(permiso)
            } else {
                try {
                    val archivo = if (esp32 && administrador && archivar) ArduinoWifi(
                        ipArchivo.trim(), huellaArchivo.trim().replace(":", "").lowercase(Locale.ROOT),
                        claveArchivo.trim(), control = true
                    ) else null
                    val dispositivo = ArduinoWifi(
                        ip.trim(), huella.trim().replace(":", "").lowercase(Locale.ROOT), clave.trim(), administrador, usaArchivoPc = !esp32, destinoArchivo = archivo
                    )
                    clave = ""
                    claveArchivo = ""
                    seleccionar(dispositivo)
                } catch (_: IllegalArgumentException) {
                    mensaje = "Revisa la IPv4, la huella y la clave del puente."
                }
            }
        }) { Text("Abrir conexión Wi-Fi") }
    }
    mensaje?.let { Text(it) }
}
