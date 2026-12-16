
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
        when {
            cmd == "takeoff" -> height = 80
            cmd == "land" -> height = 0
            cmd.startsWith("up ") -> height += cmd.substringAfter(" ").toIntOrNull() ?: 20
            cmd.startsWith("down ") -> height = maxOf(0, height - (cmd.substringAfter(" ").toIntOrNull() ?: 20))
        }
        val reply = "ok".toByteArray(Charsets.UTF_8)
        cmdSocket.send(DatagramPacket(reply, reply.size, packet.address, packet.port))
    }
}