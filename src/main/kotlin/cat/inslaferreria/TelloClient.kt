package cat.inslaferreria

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

    fun setTargetIp(ip: String) {
        droneIp = ip
    }

    fun sendCommand(command: String, timeoutMs: Int = 3000): String {
        return try {
            commandSocket.soTimeout = timeoutMs
            val data = command.toByteArray(Charsets.UTF_8)
            val address = InetAddress.getByName(droneIp)
            val packet = DatagramPacket(data, data.size, address, commandPort)
            commandSocket.send(packet)

            val buffer = ByteArray(1024)
            val responsePacket = DatagramPacket(buffer, buffer.size)
            commandSocket.receive(responsePacket)
            String(responsePacket.data, 0, responsePacket.length, Charsets.UTF_8).trim()
        } catch (e: SocketTimeoutException) {
            "TIMEOUT"
        } catch (e: Exception) {
            "ERROR: ${e.message}"
        }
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
