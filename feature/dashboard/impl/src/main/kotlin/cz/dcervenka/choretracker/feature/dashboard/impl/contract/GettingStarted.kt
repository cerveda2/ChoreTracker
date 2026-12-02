package cz.dcervenka.choretracker.feature.dashboard.impl.contract

data class GettingStarted(
    val hasChores: Boolean,
    val hasOtherMembers: Boolean,
    val hasLogged: Boolean,
)
