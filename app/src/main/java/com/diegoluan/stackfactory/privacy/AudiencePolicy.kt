package com.diegoluan.stackfactory.privacy

import java.time.LocalDate
import java.time.Period

internal enum class AudienceBand { UNSET, UNKNOWN, CHILD, TEEN, ADULT }

internal object AudiencePolicy {
    fun classify(day: String, month: String, year: String, today: LocalDate): AudienceBand? {
        val date = runCatching { LocalDate.of(year.toInt(), month.toInt(), day.toInt()) }.getOrNull() ?: return null
        if (date.isAfter(today) || date.isBefore(today.minusYears(120))) return null
        val age = Period.between(date, today).years
        return when {
            age < 13 -> AudienceBand.CHILD
            age < 18 -> AudienceBand.TEEN
            else -> AudienceBand.ADULT
        }
    }

    // Conservative across target markets. Gameplay and necessary account data use existing flows.
    fun optionalRemoteAllowed(band: AudienceBand) = band == AudienceBand.ADULT
}
