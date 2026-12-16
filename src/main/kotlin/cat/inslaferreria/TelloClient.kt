package cat.inslaferreria

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

class TelloClient(
    private var droneIp: String = "192.168.10.1",
    private val commandPort: Int = 8889,
    private val telemetryPort: Int = 8890
) {
    private val commandSocket = DatagramSocket()
    private var telemetrySocket: DatagramSocket? = null
    //Protegemos el envio y la recepcion de comandos
    private val commandMutex = Mutex()

    fun setTargetIp(ip: String) {
        droneIp = ip
    }

    suspend fun sendCommand(command: String, timeoutMs: Int = 5000): String {
        var response: String = ""

        commandMutex.withLock {
            withContext(Dispatchers.IO) {
                try {
                    commandSocket.soTimeout = timeoutMs
                    val data = command.toByteArray(Charsets.UTF_8)
                    val address = InetAddress.getByName(droneIp)
                    val packet = DatagramPacket(data, data.size, address, commandPort)

                    //Enviamos el comando al dron
                    commandSocket.send(packet)

                    //Esperamos la respuesta del dron
                    val buffer = ByteArray(1024)
                    val responsePacket = DatagramPacket(buffer, buffer.size)
                    commandSocket.receive(responsePacket)

                    //Guardamos la respuesta recibida
                    response = String(
                        responsePacket.data,
                        0,
                        responsePacket.length,
                        Charsets.UTF_8
                    ).trim()
                } catch (e: SocketTimeoutException) {
                    response = "TIMEOUT"
                } catch (e: Exception) {
                    response = "ERROR: ${e.message}"
                }
            }
        }
        return response
    }

    fun startTelemetryListener(onTelemetryReceived: (String) -> Unit) {
        telemetrySocket = DatagramSocket(telemetryPort)
        val buffer = ByteArray(1024)
        while (telemetrySocket?.isClosed == false) {
            try {
                val packet = DatagramPacket(buffer, buffer.size)
                telemetrySocket?.receive(packet)
                val msg = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
                if (msg.isNotEmpty()) {
                    onTelemetryReceived(msg)
                }
            } catch (_: Exception) {
                break
            }
        }
    }

    fun close() {
        commandSocket.close()
        telemetrySocket?.close()
    }
}
