package cz.dcervenka.choretracker.feature.chores.impl.contract

import cz.dcervenka.choretracker.core.model.chore.ChoreCategory
import cz.dcervenka.choretracker.core.model.chore.ChoreSchedule

data class StarterChore(
    val name: String,
    val category: ChoreCategory,
    val schedule: ChoreSchedule,
)
