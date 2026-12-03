package com.example.temperatura

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.temperatura.ui.theme.TemperaturaTheme
import java.text.NumberFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

class MainActivity : ComponentActivity() {
    private var sesion by mutableStateOf<SesionLocal?>(null)
    private var enPrimerPlano by mutableStateOf(false)
    private val relojSesion = Handler(Looper.getMainLooper())
    private val expiracion = Runnable { cerrarSesion() }

    override fun onStart() {
        super.onStart()
        enPrimerPlano = true
    }

    override fun onStop() {
        enPrimerPlano = false
        cerrarSesion()
        super.onStop()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        if (sesion != null) renovarSesion()
    }

    private fun renovarSesion() {
        relojSesion.removeCallbacks(expiracion)
        relojSesion.postDelayed(expiracion, 5 * 60_000L)
    }

    private fun cerrarSesion() {
        relojSesion.removeCallbacks(expiracion)
        sesion = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        val cuenta = CuentaLocal(applicationContext)
        val historial = HistorialLocal.obtener(applicationContext)
        setContent {
            BackHandler(enabled = sesion != null, onBack = ::cerrarSesion)
            TemperaturaTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = MaterialTheme.colorScheme.background
                ) { margen ->
                    val contenido = Modifier.padding(margen)
                    val acceso = sesion
                    if (!enPrimerPlano) return@Scaffold
                    if (acceso == null) {
                        PantallaLogin(cuenta, contenido) {
                            if (enPrimerPlano) {
                                sesion = it
                                renovarSesion()
                            }
                        }
                    } else {
                        PantallaMonitoreo(
                            acceso, cuenta, contenido, historial, salir = ::cerrarSesion
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PantallaLogin(cuenta: CuentaLocal, modifier: Modifier, ingresar: (SesionLocal) -> Unit) {
    var registrada by remember { mutableStateOf<Boolean?>(null) }
    var usuario by rememberSaveable { mutableStateOf("") }
    var contrasena by remember { mutableStateOf("") }
    var mensaje by remember { mutableStateOf<String?>(null) }
    var verificando by remember { mutableStateOf(false) }
    var finBloqueo by remember { mutableStateOf(0L) }
    var segundos by remember { mutableStateOf(0L) }
    val bloqueado = finBloqueo != 0L

    fun bloquear(duracion: Long) {
        if (duracion <= 0) return
        segundos = (duracion + 999) / 1000
        finBloqueo = SystemClock.elapsedRealtime() + duracion
    }

    LaunchedEffect(finBloqueo) {
        if (finBloqueo == 0L) return@LaunchedEffect
        while (true) {
            val restante = finBloqueo - SystemClock.elapsedRealtime()
            if (restante <= 0) {
                finBloqueo = 0L
                break
            }
            segundos = (restante + 999) / 1000
            delay(restante % 1000 + 1)
        }
    }
    val tareas = rememberCoroutineScope()

    LaunchedEffect(cuenta) {
        try {
            val (existe, espera) = withContext(Dispatchers.IO) { cuenta.estadoInicial() }
            registrada = existe
            bloquear(espera)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            mensaje = "No se pudo leer la cuenta local."
        }
    }

    ColumnaPantalla(modifier.imePadding()) {
        CabeceraTemperatura("Temperatura", "Monitoreo ambiental")
        Panel {
            val existe = registrada
            Text(
                when (existe) {
                    true -> "Acceso a tu cuenta"
                    false -> "Configura tu acceso"
                    null -> "Cuenta local"
                },
                style = MaterialTheme.typography.headlineSmall
            )
            Text(
                when (existe) {
                    true -> "Ingresa para abrir el panel de monitoreo."
                    false -> "Crea la cuenta de administrador. Usa al menos 15 caracteres en la contraseña."
                    null -> if (mensaje == null) "Cargando cuenta…" else "Cuenta local no disponible."
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
            if (existe == null && mensaje == null) CircularProgressIndicator()
            if (existe != null) {
                OutlinedTextField(
                    value = usuario,
                    onValueChange = {
                        usuario = it
                        mensaje = null
                    },
                    label = { Text("Usuario") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    enabled = !verificando && !bloqueado,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = contrasena,
                    onValueChange = {
                        contrasena = it
                        mensaje = null
                    },
                    label = { Text("Contraseña") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    enabled = !verificando && !bloqueado,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    enabled = !verificando && !bloqueado,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    onClick = {
                        if (!verificando && !bloqueado) {
                            val nombre = usuario.trim()
                            mensaje = when {
                                nombre.isBlank() || contrasena.isBlank() -> "Completa ambos campos."
                                nombre.length > 50 -> "El usuario admite hasta 50 caracteres."
                                contrasena.length > 256 || contrasena.codePointCount(0, contrasena.length) > 128 ->
                                    "Usa hasta 128 caracteres en la contraseña."
                                !existe && contrasena.codePointCount(0, contrasena.length) < CuentaLocal.MINIMO_CLAVE ->
                                    "Usa al menos 15 caracteres en la contraseña."
                                else -> null
                            }
                            if (mensaje == null) {
                                verificando = true
                                tareas.launch {
                                    try {
                                        if (!existe) {
                                            val creada = cuenta.registrar(nombre, contrasena)
                                            registrada = true
                                            mensaje = if (creada) "Cuenta creada. Ahora inicia sesión." else "Ya existe una cuenta local."
                                        } else {
                                            when (val resultado = cuenta.autenticar(nombre, contrasena)) {
                                                is ResultadoAcceso.Correcto -> ingresar(resultado.sesion)
                                                is ResultadoAcceso.Incorrecto ->
                                                    mensaje = "Usuario o contraseña incorrectos. Intentos restantes: ${resultado.restantes}."
                                                is ResultadoAcceso.Bloqueado -> bloquear(resultado.milisegundos)
                                            }
                                        }
                                    } catch (error: CancellationException) {
                                        throw error
                                    } catch (_: Exception) {
                                        mensaje = "No se pudo acceder a la cuenta local."
                                    } finally {
                                        contrasena = ""
                                        verificando = false
                                    }
                                }
                            }
                        }
                    }
                ) {
                    Text(if (verificando) "Procesando…" else if (existe) "Iniciar sesión" else "Crear cuenta")
                }
            }
            if (bloqueado) Text("Acceso bloqueado temporalmente. Reintenta en $segundos s.")
            mensaje?.let {
                Text(
                    it,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CrearUsuarioFinal(cuenta: CuentaLocal, acceso: SesionLocal) {
    var usuario by remember { mutableStateOf("") }
    var contrasena by remember { mutableStateOf("") }
    var mensaje by remember { mutableStateOf<String?>(null) }
    var guardando by remember { mutableStateOf(false) }
    val tareas = rememberCoroutineScope()

    Panel {
        Text("Crear usuario final", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = usuario,
            onValueChange = {
                usuario = it
                mensaje = null
            },
            label = { Text("Nombre de usuario final") },
            singleLine = true,
            enabled = !guardando,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = contrasena,
            onValueChange = {
                contrasena = it
                mensaje = null
            },
            label = { Text("Contraseña del usuario final") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
            enabled = !guardando,
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            enabled = !guardando,
            onClick = {
                val nombre = usuario.trim()
                val clave = contrasena
                if (nombre.isBlank() || nombre.length > 50) {
                    mensaje = "Ingresa un nombre de usuario de hasta 50 caracteres."
                } else if (clave.isBlank() || clave.codePointCount(0, clave.length) !in CuentaLocal.MINIMO_CLAVE..128) {
                    mensaje = "Usa una contraseña de 15 a 128 caracteres."
                } else {
                    guardando = true
                    tareas.launch {
                        try {
                            if (cuenta.crearUsuarioFinal(acceso, nombre, clave)) {
                                usuario = ""
                                mensaje = "Usuario final creado."
                            } else {
                                mensaje = "Ese nombre de usuario ya existe."
                            }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            mensaje = "No se pudo crear el usuario final."
                        } finally {
                            contrasena = ""
                            guardando = false
                        }
                    }
                }
            }
        ) { Text(if (guardando) "Guardando…" else "Crear usuario final") }
        mensaje?.let {
            Text(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}

@Composable
private fun PantallaMonitoreo(
    acceso: SesionLocal,
    cuenta: CuentaLocal,
    modifier: Modifier,
    historial: HistorialLocal,
    salir: () -> Unit
) {
    val esAdministrador = acceso.rol == Rol.ADMINISTRADOR
    var dispositivo by remember { mutableStateOf<DispositivoIoT?>(null) }
    val simulacion = dispositivo is DispositivoSimulado
    val permiteControl = esAdministrador &&
        (simulacion || (dispositivo as? ArduinoSerie)?.permiteControl == true)
    val estados = remember(dispositivo) {
        dispositivo?.estados ?: flowOf(EstadoIoT(Conexion.PENDIENTE))
    }
    var estado by remember(dispositivo) { mutableStateOf(EstadoIoT(Conexion.PENDIENTE)) }
    var lecturas by remember { mutableStateOf(emptyList<LecturaGuardada>()) }
    var errorHistorial by remember { mutableStateOf(false) }

    var archivoPendiente by remember(dispositivo) { mutableStateOf(false) }

    LaunchedEffect(dispositivo) {
        val wifi = dispositivo as? ArduinoWifi
        try {
            lecturas = historial.recientes()
            errorHistorial = false
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            errorHistorial = true
        }
        var ultimaMedicion: Medicion? = null
        try {
            estados.collect { recibido ->
                val muestra = recibido.medicion?.takeIf {
                    recibido.conexion == Conexion.CONECTADA && it.esValida
                }
                estado = recibido.copy(medicion = muestra)
                val lote = recibido.recuperadas.ifEmpty { listOfNotNull(muestra) }
                val ultima = lote.lastOrNull()
                if (ultima != null && (ultima.idArduino?.let { it != ultimaMedicion?.idArduino }
                        ?: (ultima != ultimaMedicion))) {
                    try {
                        lecturas = historial.guardar(lote, simulacion)
                        ultimaMedicion = ultima
                        errorHistorial = false
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        errorHistorial = true
                    }
                }
                if (wifi?.permiteControl == true && wifi.archivoExternoDisponible && recibido.conexion == Conexion.CONECTADA) {
                    try {
                        val pendientes = historial.loteArchivo(wifi.usaArchivoPc)
                        archivoPendiente = pendientes.length() > 0
                        if (archivoPendiente && wifi.archivar(pendientes)) {
                            historial.confirmarArchivo(pendientes.keys().asSequence().toSet())
                            archivoPendiente = false
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        archivoPendiente = true
                    }
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            estado = estado.copy(conexion = Conexion.DESCONECTADA, medicion = null)
        }
    }
    var esperando by remember(dispositivo) { mutableStateOf(false) }
    var aviso by remember(dispositivo) { mutableStateOf<String?>(null) }
    val tareas = rememberCoroutineScope()
    val formato = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 } }
    val medicion = estado.medicion

    val enviar: (Boolean, Boolean) -> Unit = { activar, riego ->
        val actual = dispositivo
        if (permiteControl && !esperando && actual != null && estado.conexion == Conexion.CONECTADA) {
            esperando = true
            aviso = null
            tareas.launch {
                try {
                    val confirmado = withTimeoutOrNull(5_000) {
                        if (riego) (actual as? ArduinoSerie)?.solicitarRiego(activar)
                        else actual.solicitarActivacion(activar)
                    }
                    aviso = when {
                        confirmado == null -> "Sin confirmación. Revisa el estado antes de repetir."
                        (confirmado == EstadoActuador.ACTIVADO) != activar ->
                            "El Arduino mantuvo otro estado. Revisa sensores, modo automático y límites."
                        else -> if (simulacion) "Confirmación recibida del simulador." else "Confirmación recibida del Arduino."
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    aviso = "Error al enviar. No se recibió confirmación."
                } finally {
                    esperando = false
                }
            }
        }
    }

    PanelMonitoreo(
        acceso = acceso,
        modifier = modifier,
        estado = estado,
        temperatura = medicion?.let { formato.format(it.temperatura) },
        humedad = medicion?.humedad?.let { formato.format(it) },
        modo = when (dispositivo) {
            is DispositivoSimulado -> "Simulación"
            is ArduinoWifi -> if ((dispositivo as ArduinoWifi).usaArchivoPc) "Arduino por puente PC"
                else "Invernadero por Wi-Fi"
            else -> "Conexión con Arduino"
        },
        soloTemperatura = (dispositivo as? ArduinoWifi)?.usaArchivoPc == true,
        suelo = medicion?.suelo,
        permisoControl = permiteControl,
        archivoPendiente = archivoPendiente,
        lecturas = lecturas,
        errorHistorial = errorHistorial,
        esperando = esperando,
        aviso = aviso,
        controlesDisponibles = permiteControl && dispositivo != null &&
            estado.conexion == Conexion.CONECTADA && !esperando,
        enviar = enviar,
        configurarConexion = { ConfigurarConexion(esAdministrador, dispositivo != null, esperando) { dispositivo = it } },
        salir = salir,
        gestionarUsuarios = { CrearUsuarioFinal(cuenta, acceso) }
    )
}


