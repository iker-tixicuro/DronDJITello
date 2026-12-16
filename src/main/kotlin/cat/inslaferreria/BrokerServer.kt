package cat.inslaferreria

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.FileInputStream
import java.io.InputStreamReader
import java.io.PrintWriter
import java.security.KeyStore
import java.time.Instant
import java.util.Collections
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

fun main() = runBlocking {
    println("=== INICIANT TELLO MISSION CONTROL HUB (BROKER) ===")

    val tello = TelloClient("192.168.10.1")
    var simulatorProcess: Process? = null

    Runtime.getRuntime().addShutdownHook(Thread {
        println("\n[SHUTDOWN] Tancant recursos i processos fills...")
        simulatorProcess?.destroyForcibly()
        tello.close()
    })

    print("[AUTO-DETECT] Comprovant connexió amb DJI Tello real a 192.168.10.1... ")

    val probe = tello.sendCommand("command", timeoutMs = 1500)

    if (probe == "ok") {
        println("DETECTAT! (Mode Real)")
    } else {
        println("NO DETECTAT ($probe). Iniciant Mode Simulació via ProcessBuilder...")
        tello.setTargetIp("127.0.0.1")
        simulatorProcess = startSimulatorProcess()
        delay(1000)
        tello.sendCommand("command", timeoutMs = 2000)
    }

    //Configuramos la difusion de telemetria
    val telemetryFlow = MutableSharedFlow<Telemetry>(
        replay = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    //Guardamos la ultima captura de telemetria
    val latestTelemetry = AtomicReference<Telemetry>(Telemetry())

    //Guardamos el historial de comandos
    val commandHistory = Collections.synchronizedList(
        mutableListOf<CommandLog>()
    )

    //Generamos identificadores unicos para los comandos
    val commandId = AtomicLong(0)

    launch(Dispatchers.IO) {
        tello.startTelemetryListener { data ->

            //Convertimos el String recibido en un objeto Telemetry
            val telemetry: Telemetry = parseTelemetry(data)

            latestTelemetry.set(telemetry)
            telemetryFlow.tryEmit(telemetry)
        }
    }

    //Configuración del gestor de turnos
    val queueManager = FlightQueueManager(this) {
        val response: String = tello.sendCommand("land")

        addCommandLog(commandHistory, commandId, "SYSTEM", "land", response)

        if (response != "ok") {
            println("[ERROR] No s'ha confirmat l'aterratge: $response")
        }
    }

    val restServer = RestApiServer(
        port = 8080,
        queueManager = queueManager,
        historyProvider = {
            synchronized(commandHistory) {
                commandHistory.toList()
            }
        },
        telemetryProvider = {
            latestTelemetry.get()
        }
    )
    restServer.start()

    val sslServerSocket = createSslServerSocket(9000)
    println("[SSL SERVER] Broker escoltant connexions segures TCP/TLS al port 9000...")

    while (isActive) {
        val clientSocket = withContext(Dispatchers.IO) {
            sslServerSocket.accept() as SSLSocket
        }

        launch(Dispatchers.IO) {
            handleSslClient(
                clientSocket,
                queueManager,
                telemetryFlow,
                tello,
                commandHistory,
                commandId
            )
        }
    }
}

///Convertimos la telemetria UDP en datos estructurados
private fun parseTelemetry(data: String): Telemetry {
    val values = mutableMapOf<String, Int?>()

    for (field in data.split(";")) {
        val parts = field.split(":", limit = 2)

        if (parts.size == 2) {
            values[parts[0].trim()] = parts[1].trim().toIntOrNull()
        }
    }

    return Telemetry(
        battery = values["bat"]?.takeIf { it in 0..100 },
        height = values["h"],
        temperatureLow = values["templ"],
        temperatureHigh = values["temph"],
        velocityX = values["vgx"],
        velocityY = values["vgy"],
        velocityZ = values["vgz"]
    )
}

//Registramos un comando en el historial
private fun addCommandLog(
    history: MutableList<CommandLog>,
    commandId: AtomicLong,
    username: String,
    command: String,
    response: String
) {
    synchronized(history) {
        history.add(
            CommandLog(
                id = commandId.incrementAndGet(),
                timestamp = Instant.now().toString(),
                username = username,
                command = command,
                response = response
            )
        )
    }
}

private fun startSimulatorProcess(): Process {
    val javaBin = System.getProperty("java.home") + "/bin/java"
    val classpath = System.getProperty("java.class.path")

    val pb = ProcessBuilder(
        javaBin,
        "-cp",
        classpath,
        "cat.inslaferreria.TelloSimulatorKt"
    )

    pb.redirectErrorStream(true)

    val proc = pb.start()

    Thread {
        BufferedReader(
            InputStreamReader(proc.inputStream)
        ).useLines { lines ->
            lines.forEach { println("  $it") }
        }
    }.apply {
        isDaemon = true
        start()
    }

    return proc
}

private fun createSslServerSocket(port: Int): SSLServerSocket {

    //Cargamos el almacen de claves del servidor
    val ks = KeyStore.getInstance("JKS")

    val password: String = System.getenv("TELLO_KEYSTORE_PASSWORD")
        ?: throw IllegalStateException("Falta TELLO_KEYSTORE_PASSWORD")

    FileInputStream("keystore.jks").use { fis ->
        ks.load(fis, password.toCharArray())
    }

    //Configuramos la clave privada y el certificado del servidor
    val kmf = KeyManagerFactory.getInstance(
        KeyManagerFactory.getDefaultAlgorithm()
    )

    kmf.init(ks, password.toCharArray())

    //Creamos el contexto SSL/TLS
    val ctx = SSLContext.getInstance("TLS")
    ctx.init(kmf.keyManagers, null, null)

    //Creamos el socket seguro del servidor
    return ctx.serverSocketFactory.createServerSocket(port) as SSLServerSocket
}

private suspend fun handleSslClient(
    socket: SSLSocket,
    queueManager: FlightQueueManager,
    telemetryFlow: MutableSharedFlow<Telemetry>,
    tello: TelloClient,
    history: MutableList<CommandLog>,
    commandId: AtomicLong
) = coroutineScope {

    val reader = BufferedReader(
        InputStreamReader(socket.inputStream)
    )

    val writer = PrintWriter(socket.outputStream, true)

    val json = Json {
        encodeDefaults = true
        explicitNulls = true
    }

    var session: ConnectedPilot? = null
    var telemetryJob: Job? = null

    try {
        val loginLine = reader.readLine() ?: return@coroutineScope
        val parts = loginLine.split(":")

        if (
            parts.size != 3 ||
            parts[0] != "LOGIN" ||
            !AuthManager.authenticate(parts[1], parts[2])
        ) {
            writer.println("AUTH_ERROR:Credencials invàlides")
            return@coroutineScope
        }

        val authenticatedUser: String = parts[1]
        writer.println("AUTH_OK:Benvingut $authenticatedUser")
        println("[SSL] Usuari '$authenticatedUser' autenticat des de ${socket.inetAddress.hostAddress}")

        telemetryJob = launch {
            telemetryFlow.collect { data ->

                //Serializamos el objeto Telemetry a JSON
                val telemetryJson: String = json.encodeToString(data)

                writer.println("TELEMETRY:$telemetryJson")
            }
        }

        //Creamos la sesion del cliente
        val pilot = ConnectedPilot(authenticatedUser) { msg ->
            writer.println(msg)
        }

        session = pilot
        queueManager.enqueueOrGrant(pilot)

        while (isActive) {
            val line = withContext(Dispatchers.IO) {
                reader.readLine()
            } ?: break

            when {
                line == "RELEASE" -> {
                    queueManager.releaseTurn(pilot)
                }

                line == "REQUEST_TURN" -> {
                    queueManager.enqueueOrGrant(pilot)
                }

                line.startsWith("COMMAND:") -> {
                    val cmdPart = line.substringAfter("COMMAND:").substringBefore(";")
                    val tokenPart = line.substringAfter("TOKEN:", "")

                    //Validamos la sesion y ejecutamos el comando
                    val valid: Boolean = queueManager.executeCommand(pilot, tokenPart) {
                        val droneReply: String = tello.sendCommand(cmdPart)

                        //Guardamos el comando en el historial
                        addCommandLog(history, commandId, authenticatedUser, cmdPart, droneReply)

                        writer.println("CMD_RESULT:$cmdPart -> $droneReply")
                    }

                    if (!valid) {
                        writer.println("CMD_REJECTED:Token invàlid o torn no actiu")
                    }
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        println("[SSL] Error: ${e.message}")
    } finally {
        telemetryJob?.cancel()
        try {
            //Liberamos el turno de la sesion desconectada
            withContext(NonCancellable) {
                session?.let {
                    queueManager.releaseTurn(it, "Client desconnectat")
                }
            }
        } finally {
            socket.close()
        }
    }
}


