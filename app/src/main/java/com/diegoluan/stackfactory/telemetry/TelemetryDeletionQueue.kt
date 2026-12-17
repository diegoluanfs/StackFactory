package com.diegoluan.stackfactory.telemetry

/** Pending requests are bound to the identity that actually requested deletion. */
internal data class TelemetryDeletionQueue(
    val owners: Set<String> = emptySet(),
    val unresolvedLegacy: Boolean = false
) {
    fun migrate(legacyPending: Boolean, legacyOwner: String?): TelemetryDeletionQueue =
        if (!legacyPending) this
        else if (legacyOwner.isNullOrBlank()) copy(unresolvedLegacy = true)
        else request(legacyOwner)

    fun request(uid: String?): TelemetryDeletionQueue =
        if (uid.isNullOrBlank()) this else copy(owners = owners + uid)

    fun pending(uid: String?): Boolean = uid != null && uid in owners

    fun complete(uid: String): TelemetryDeletionQueue = copy(owners = owners - uid)
}
