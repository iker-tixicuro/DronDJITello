
package cat.inslaferreria

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread
import kotlin.random.Random

fun main() {
    println("[SIMULADOR] Arrencant simulador UDP DJI Tello (ports 8889 / 8890)...")
    val cmdSocket = DatagramSocket(8889)
    val telemetrySocket = DatagramSocket()
    var battery = 100
    var height = 0

    //Guardamos el estado del dron
    var isFlying: Boolean = false
    thread(isDaemon = true) {
        val target = InetAddress.getByName("127.0.0.1")
        while (true) {
            val state = "pitch:0;roll:0;yaw:0;vgx:0;vgy:0;vgz:0;templ:45;temph:48;tof:$height;h:$height;bat:$battery;baro:10.50;time:12;agx:0.00;agy:0.00;agz:-1.00;"
            val bytes = state.toByteArray(Charsets.UTF_8)
            telemetrySocket.send(DatagramPacket(bytes, bytes.size, target, 8890))
            Thread.sleep(1000)
            if (height > 0 && battery > 10 && Random.nextInt(5) == 0) battery--
        }
    }

    val buffer = ByteArray(1024)

    while (true) {
        val packet = DatagramPacket(buffer, buffer.size)
        cmdSocket.receive(packet)
        val cmd = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
        println("[SIMULADOR] Ordre rebuda: $cmd")
        var response: String = "ok"

        //Separamos el comando de su parametro
        val command: String = cmd.substringBefore(" ")
        val value: Int? = cmd.substringAfter(" ", "").toIntOrNull()

        when {
            //Activamos el modo SDK
            cmd == "command" -> response = "ok"

            //Despegamos el dron
            cmd == "takeoff" -> {
                if (!isFlying) {
                    height = 80
                    isFlying = true
                } else {
                    response = "error"
                }
            }

            //Aterrizamos el dron
            cmd == "land" -> {
                height = 0
                isFlying = false
            }

            //Consultamos la bateria y la altura
            cmd == "battery?" -> response = battery.toString()

            cmd == "height?" -> response = "${height}cm"

            //Validamos los desplazamientos
            command in listOf("up", "down", "forward", "back", "left", "right") -> {
                if (isFlying && value != null && value in 20..500) {
                    when (command) {
                        "up" -> height += value
                        "down" -> height = maxOf(1, height - value)
                    }
                } else {
                    response = "error"
                }
            }
            //Validamos los giros
            command in listOf("cw", "ccw") -> {
                if (!isFlying || value == null || value !in 1..360) {
                    response = "error"
                }
            }
            //Rechazamos los comandos desconocidos
            else -> response = "error"
        }
        //Enviamos la respuesta mediante UDP
        val reply = response.toByteArray(Charsets.UTF_8)
        cmdSocket.send(
            DatagramPacket(reply, reply.size, packet.address, packet.port)
        )
    }
}