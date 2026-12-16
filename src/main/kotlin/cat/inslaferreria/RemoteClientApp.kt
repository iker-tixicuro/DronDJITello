package cat.inslaferreria

import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.FileInputStream
import java.io.InputStreamReader
import java.io.PrintWriter
import java.security.KeyStore
import java.util.Scanner
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import kotlin.concurrent.thread

fun main() {
    val scanner = Scanner(System.`in`)
    println("=== CLIENT REMOT TELLO (CONNEXIÓ SSL/TLS) ===")
    print("Usuari: ")
    val username = scanner.nextLine().trim()
    print("Contrasenya: ")
    val password = scanner.nextLine()


    //Establecemos la conexion segura con el Broker
    val socket: SSLSocket

    try {
        socket = createSslClientSocket("127.0.0.1", 9000)
    } catch (e: Exception) {
        println("[ERROR] ${e.message}")
        scanner.close()
        return
    }

    val currentToken = AtomicReference<String?>(null)
    val connected = AtomicBoolean(true)

    try{
        val reader = BufferedReader(InputStreamReader(socket.inputStream))
        val writer = PrintWriter(socket.outputStream, true)

        //Enviamos las credenciales al Broker
        writer.println("LOGIN:$username:$password")

        //Comprobamos si se ha producido un error de escritura
        if (writer.checkError()) {
            throw IllegalStateException("Error enviant les credencials")
        }

        //Esperamos la respuesta de autenticacion
        val authResponse: String? = reader.readLine()

        if (authResponse == null || !authResponse.startsWith("AUTH_OK:")) {
            println("[ERROR] Autenticació incorrecta o connexió tancada.")
            return
        }

        println(authResponse)

        // Fil en segundo plano para ecuchar i telemetria del Broker
        thread(isDaemon = true) {
            try {
                //Guardamos el momento de la ultima visualizacion
                var lastTelemetryTime: Long = 0L

                while (connected.get()) {
                    val msg: String = reader.readLine() ?: break


                    when {
                        msg.startsWith("ROLE:PILOT;") -> {
                            //Extraemos el token del mensaje recibido
                            val token: String = msg
                                .substringAfter("TOKEN:", "")
                                .substringBefore(";")

                            //Guardamos el token del piloto
                            if (token.isNotBlank()) {
                                currentToken.set(token)

                                println("\n[TORN CONCEDIT] Ets el PILOT ACTIU!")
                                println("Comandes del dron: takeoff, land, up 20, down 20")
                                println("Comandes del sistema: release, request_turn, exit")
                                print("> ")
                            }
                        }
                        msg.startsWith("ROLE:OBSERVER;") -> {

                            //Extraemos la posicion en la cola
                            val position: String = msg.substringAfter("QUEUE_POS:", "")

                            //El observador no tiene token de vuelo
                            currentToken.set(null)

                            println("\n[MODE OBSERVADOR] Posició a la cua: $position")
                        }

                        msg.startsWith("REVOKED:") -> {
                            //Eliminamos el token al perder el turno
                            currentToken.set(null)
                            //Extraemos el motivo de la revocacion
                            val reason: String = msg.removePrefix("REVOKED:")
                            println("\n[TORN REVOCAT] $reason")
                        }
                        msg.startsWith("TELEMETRY:") -> {
                            //Extraemos el JSON recibido
                            val telemetryJson: String = msg.removePrefix("TELEMETRY:")

                            //Convertimos el JSON en un objeto Telemetry
                            val telemetry: Telemetry = Json.decodeFromString<Telemetry>(telemetryJson)

                            val currentTime: Long = System.currentTimeMillis()

                            //Mostramos la telemetria cada 5 segundos
                            if (currentTime - lastTelemetryTime >= 5000L) {
                                println("\n[TELEMETRIA] Bateria: ${telemetry.battery}% | " +
                                        "Altura: ${telemetry.height} cm")

                                lastTelemetryTime = currentTime
                            }
                        }
                        else -> {
                            println("\n[SERVIDOR] $msg")
                            if (currentToken.get() != null) {
                                print("> ")
                            }
                        }
                    }
                }
            } catch (e: Exception) {

                if (connected.get()) {
                    println("\n[ERROR] ${e.message}")
                }

            } finally {
                //Actualizamos el estado de la conexion
                connected.set(false)
                //Eliminamos el token
                currentToken.set(null)
                //Cerramos el socket
                socket.close()
                println("\n[DESCONNECTAT] Connexió amb el Broker tancada.")
            }
        }

        //Bucle de lectura de comandos del usuario
        while (connected.get() && scanner.hasNextLine()) {

            val cmd: String = scanner.nextLine().trim()

            if (!connected.get()) {
                break
            }

            when {

                cmd.isBlank() -> {
                    continue
                }
                //Desconectamos el cliente del Broker
                cmd.equals("exit", ignoreCase = true) -> {
                    connected.set(false)
                    break
                }
                //Liberamos el turno actual
                cmd.equals("release", ignoreCase = true) -> {
                    writer.println("RELEASE")
                }
                //Solicitamos un nuevo turno
                cmd.equals("request_turn", ignoreCase = true) -> {
                    writer.println("REQUEST_TURN")
                }
                //Enviamos un comando al dron
                else -> {
                    val token: String? = currentToken.get()
                    if (token != null) {
                        writer.println("COMMAND:$cmd;TOKEN:$token")

                    } else {
                        println("[AVÍS] No tens el torn actiu.")
                    }
                }
            }
            //Comprobamos si se ha producido un error de escritura
            if (writer.checkError()) {
                println("[ERROR] No s'ha pogut enviar la comanda.")
                break
            }
        }
    }catch (e: Exception) {

        println("[ERROR] ${e.message}")

    } finally {

        //Cerramos los recursos del cliente
        connected.set(false)
        currentToken.set(null)

        try {
            socket.close()
        } finally {
            scanner.close()
        }
    }
}

private fun createSslClientSocket(host: String, port: Int): SSLSocket {

    //Cargamos el almacen de certificados de confianza
    val ts = KeyStore.getInstance("JKS")
    val password: String = System.getenv("TELLO_TRUSTSTORE_PASSWORD")
        ?: throw IllegalStateException("Falta TELLO_TRUSTSTORE_PASSWORD")

    FileInputStream("truststore.jks").use { fis ->
        ts.load(fis, password.toCharArray())
    }
    //Configuramos los certificados en los que confia el cliente
    val tmf = TrustManagerFactory.getInstance(
        TrustManagerFactory.getDefaultAlgorithm()
    )
    tmf.init(ts)

    //Creamos el contexto SSL/TLS
    val ctx = SSLContext.getInstance("TLS")
    ctx.init(null, tmf.trustManagers, null)

    //Creamos el socket seguro
    val socket = ctx.socketFactory.createSocket(host, port) as SSLSocket

    try {

        //Activamos la verificacion de identidad del servidor
        val params = socket.sslParameters
        params.endpointIdentificationAlgorithm = "HTTPS"
        socket.sslParameters = params

        //Iniciamos la negociacion TLS
        socket.startHandshake()

    } catch (e: Exception) {
        socket.close()
        throw e
    }
    return socket
}