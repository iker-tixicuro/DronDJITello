package cat.inslaferreria

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.net.InetSocketAddress

class RestApiServer(
    private val port: Int = 8080,
    private val queueManager: FlightQueueManager,
    private val historyProvider: () -> List<CommandLog>,
    private val telemetryProvider: () -> Telemetry


){
    private val server: HttpServer =
        HttpServer.create(InetSocketAddress(port), 0)

    val boundPort: Int
        get() = server.address.port

    private val json: Json = Json {
        encodeDefaults = true
        explicitNulls = true
    }

    fun start() {
        registerGetEndpoint("/api/v1/queue") {
            runBlocking {
                queueManager.getStatusJson()
            }
        }

        registerGetEndpoint("/api/v1/history") {
            val history: List<CommandLog> = historyProvider()
            json.encodeToString(mapOf("history" to history))
        }

        registerGetEndpoint("/api/v1/telemetry") {
            val telemetry: Telemetry = telemetryProvider()
            json.encodeToString(telemetry)
        }

        server.start()

    }

    fun stop() {
        server.stop(0)
    }

    private fun registerGetEndpoint(
        path: String,
        provider: () -> String
    ) {
        server.createContext(path) { exchange ->
            try {
                if (exchange.requestURI.path != path) {
                    exchange.sendResponseHeaders(404, -1)
                } else if (exchange.requestMethod == "GET") {
                    val responseJson: String = provider()
                    respond(exchange, 200, responseJson)
                } else {
                    methodNotAllowed(exchange)
                }
            } catch (e: Exception) {
                println("[REST] Error: ${e.message}")

                if (exchange.responseCode == -1) {
                    exchange.sendResponseHeaders(500, -1)
                }
            } finally {
                exchange.close()
            }
        }
    }

    //Enviamoso la respuesta HTTP en formato json
    private fun respond(exchange: HttpExchange, code: Int, json: String) {
        val bytes: ByteArray = json.toByteArray(Charsets.UTF_8)

        exchange.responseHeaders.set("Content-Type", "application/json; charset=UTF-8")
        exchange.sendResponseHeaders(code, bytes.size.toLong())

        exchange.responseBody.use {
            it.write(bytes)
        }
    }

    private fun methodNotAllowed(exchange: HttpExchange) {
        exchange.responseHeaders.set("Allow", "GET")
        exchange.sendResponseHeaders(405, -1)
    }
}

