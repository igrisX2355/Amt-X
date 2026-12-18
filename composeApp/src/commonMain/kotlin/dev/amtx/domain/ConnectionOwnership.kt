package dev.amtx.domain

/** A retained session owns USB even when its toolkit is closed or another page is visible. */
data class ConnectionOwnership(
    val platformWaiting: Boolean,
    val platformConnected: Boolean,
    val mediaTekWaiting: Boolean,
    val mediaTekConnected: Boolean,
    val platformForceFastboot: Boolean = false,
) {
    val platformOwnsTransport: Boolean get() = platformWaiting || platformConnected || platformForceFastboot
    val mediaTekOwnsTransport: Boolean get() = mediaTekWaiting || mediaTekConnected
    val platformEnabled: Boolean get() = !mediaTekOwnsTransport
    val mediaTekEnabled: Boolean get() = !platformOwnsTransport
}
