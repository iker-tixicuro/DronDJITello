package cat.inslaferreria

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.LinkedList

data class ConnectedPilot(
    val username: String,
    val notifyClient: suspend (String) -> Unit
)

class FlightQueueManager(
    private val scope: CoroutineScope,
    private val onEmergencyLand: suspend () -> Unit
) {
    private val mutex = Mutex()
    private val queue = LinkedList<ConnectedPilot>()

    var activePilot: ConnectedPilot? = null
        private set
    var activeToken: String? = null
        private set

    private var turnJob: Job? = null
    private var lastActivityTime: Long = 0L

    init {
        scope.launch {
            while (isActive) {
                delay(3000)
                mutex.withLock {
                    if (activePilot != null && System.currentTimeMillis() - lastActivityTime > 15_000L) {
                        println("[WATCHDOG] Inactivitat detectada a ${activePilot?.username}. Aterrant dron per seguretat!")
                        onEmergencyLand()
                        revokeCurrentLocked("Watchdog: Inactivitat superior a 15 segons")
                    }
                }
            }
        }
    }

    suspend fun enqueueOrGrant(pilot: ConnectedPilot) {
        mutex.withLock {
            if (activePilot == null) {
                grantLocked(pilot)
            }else if (activePilot !== pilot && queue.none { it === pilot }) {
                queue.add(pilot)
                val pos = queue.size
                scope.launch { pilot.notifyClient("ROLE:OBSERVER;QUEUE_POS:$pos") }
            }
        }
    }

    suspend fun executeCommand(
        pilot: ConnectedPilot,
        token: String,
        action: suspend () -> Unit
    ): Boolean {
        var valid = false

        mutex.withLock {
            if (activePilot === pilot &&
                token.isNotBlank() &&
                token == activeToken
            ) {
                lastActivityTime = System.currentTimeMillis()
                action()
                valid = true
            }
        }

        return valid
    }

    suspend fun releaseTurn(
        pilot: ConnectedPilot,
        reason: String = "Torn alliberat pel pilot"
    ) {
        mutex.withLock {
            if (activePilot === pilot) {
                //Aterrizamos el dron antes de conceder otro turno
                onEmergencyLand()
                revokeCurrentLocked(reason)
            } else {
                //Eliminamos la sesion de la cola
                queue.removeIf { it === pilot }

                //Actualizamos las posiciones de los observadores
                queue.forEachIndexed { idx, p ->
                    scope.launch {
                        p.notifyClient("ROLE:OBSERVER;QUEUE_POS:${idx + 1}")
                    }
                }
            }
        }
    }

    private fun grantLocked(pilot: ConnectedPilot) {
        val token = AuthManager.newToken()
        activePilot = pilot
        activeToken = token
        lastActivityTime = System.currentTimeMillis()

        println("[CUA] Control atorgat a '${pilot.username}'")
        scope.launch { pilot.notifyClient("ROLE:PILOT;TOKEN:$token;TIMEOUT:60") }

        turnJob?.cancel()
        turnJob = scope.launch {
            delay(60_000L)
            mutex.withLock {
                if (activePilot === pilot && activeToken == token) {
                    onEmergencyLand()
                    revokeCurrentLocked("Timeout màxim de 60 segons esgotat")
                }
            }
        }
    }

    private fun revokeCurrentLocked(reason: String) {
        val oldPilot = activePilot ?: return
        turnJob?.cancel()
        activePilot = null
        activeToken = null
        println("[CUA] Control revocat a '${oldPilot.username}': $reason")
        scope.launch { oldPilot.notifyClient("REVOKED:$reason") }

        if (queue.isNotEmpty()) {
            val nextPilot = queue.poll()
            grantLocked(nextPilot)
        }
        queue.forEachIndexed { idx, p ->
            scope.launch { p.notifyClient("ROLE:OBSERVER;QUEUE_POS:${idx + 1}") }
        }
    }

    suspend fun getStatusJson(): String = mutex.withLock {
        val pilotStr = activePilot?.username?.let { "\"$it\"" } ?: "null"
        val listStr = queue.joinToString(",") { "\"${it.username}\"" }
        """{"activePilot":$pilotStr,"waitingQueue":[$listStr]}"""
    }
}



