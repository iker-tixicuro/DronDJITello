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
    private val onEmergencyLand: () -> Unit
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
            } else if (activePilot?.username != pilot.username && queue.none { it.username == pilot.username }) {
                queue.add(pilot)
                val pos = queue.size
                scope.launch { pilot.notifyClient("ROLE:OBSERVER;QUEUE_POS:$pos") }
            }
        }
    }

    suspend fun verifyToken(token: String): Boolean = mutex.withLock {
        if (token.isNotBlank() && token == activeToken) {
            lastActivityTime = System.currentTimeMillis()
            true
        } else {
            false
        }
    }

    suspend fun releaseTurn(username: String, reason: String = "Torn alliberat pel pilot") {
        mutex.withLock {
            if (activePilot?.username == username) {
                revokeCurrentLocked(reason)
            } else {
                queue.removeIf { it.username == username }
            }
        }
    }

    private fun grantLocked(pilot: ConnectedPilot) {
        val token = AuthManager.newToken()
        activePilot = pilot
        activeToken = token
        lastActivityTime = System.currentTimeMillis()

        println("[CUA] Control atorgat a '${pilot.username}' (Token: $token)")
        scope.launch { pilot.notifyClient("ROLE:PILOT;TOKEN:$token;TIMEOUT:60") }

        turnJob?.cancel()
        turnJob = scope.launch {
            delay(60_000L)
            mutex.withLock {
                if (activePilot?.username == pilot.username) {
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



