package cat.inslaferreria

import kotlinx.serialization.Serializable

@Serializable
data class CommandLog(
    val id: Long,
    val timestamp: String,
    val username: String,
    val command: String,
    val response: String
)