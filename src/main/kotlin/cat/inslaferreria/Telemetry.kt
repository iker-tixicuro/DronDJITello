package cat.inslaferreria

import kotlinx.serialization.Serializable

@Serializable
data class Telemetry(
    val battery: Int? = null,
    val height: Int? = null,
    val temperatureLow: Int? = null,
    val temperatureHigh: Int? = null,
    val velocityX: Int? = null,
    val velocityY: Int? = null,
    val velocityZ: Int? = null
)