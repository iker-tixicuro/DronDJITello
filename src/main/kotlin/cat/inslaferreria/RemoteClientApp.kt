package cat.inslaferreria

import java.io.BufferedReader
import java.io.FileInputStream
import java.io.InputStreamReader
import java.io.PrintWriter
import java.security.KeyStore
import java.util.Scanner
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
    val password = scanner.nextLine().trim()

    val socket = createSslClientSocket("127.0.0.1", 9000)
    val reader = BufferedReader(InputStreamReader(socket.inputStream))
    val writer = PrintWriter(socket.outputStream, true)

    var currentToken: String? = null
    var isPilot = false
    // Fil en segundo plano para ecuchar i telemetria del Broker
    thread(isDaemon = true) {
        try {
            var serverMsg: String?
            while (reader.readLine().also { serverMsg = it } != null) {
                val msg = serverMsg ?: continue
                when {
                    msg.startsWith("TURN_GRANTED:") -> {
                        currentToken = msg.removePrefix("TURN_GRANTED:").trim()
                        isPilot = true
                        println("\n[TORN CONCEDIT] Ets el PILOT ACTIU! Comandes disponibles: command, takeoff, land, up 20, down 20, exit")
                        print("> ")
                    }
                    msg.startsWith("TURN_QUEUED:") -> {
                        val pos = msg.removePrefix("TURN_QUEUED:").trim()
                        isPilot = false
                        println("\n[MODE OBSERVADOR] Dron ocupat. Posició a la cua: $pos")
                    }
                    msg.startsWith("TELEMETRY:") -> {
                        // Telemetria rebuda en segon pla
                    }
                    else -> {
                        println("\n[SERVIDOR] $msg")
                        if (isPilot) print("> ")
                    }
                }
            }
        } catch (e: Exception) {
            println("\n[DESCONNECTAT] S'ha tancat la connexió amb el Broker.")
        }
    }

    // Enviamos las credenciales para autentificar
    writer.println("AUTH:$username:$password")

    // Bucle de lectura de comandes del usuario
    while (true) {
        val cmd = scanner.nextLine().trim()git add .
        git commit -m "RA1-RA5: Implementa BrokerServer SSL/TLS y RemoteClientApp"
        git push -u origin feature/ssl-broker-client

        if (cmd.equals("exit", ignoreCase = true)) {
            writer.println("EXIT")
            socket.close()
            break
        }
        if (isPilot && currentToken != null) {
            writer.println("COMMAND:$cmd;TOKEN:$currentToken")
        } else {
            println("[AVÍS] Estàs en mode OBSERVADOR o sense torn actiu. Espera el teu torn.")
        }
    }
}
private fun createSslClientSocket(host: String, port: Int): SSLSocket {
    val ks = KeyStore.getInstance("JKS")
    FileInputStream("keystore.jks").use { fis ->
        ks.load(fis, "tellopass".toCharArray())
    }
    val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
    tmf.init(ks)

    val ctx = SSLContext.getInstance("TLS")
    ctx.init(null, tmf.trustManagers, null)
    return ctx.socketFactory.createSocket(host, port) as SSLSocket
}