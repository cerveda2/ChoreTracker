package cz.dcervenka.choretracker.core.data.contract

import kotlinx.coroutines.flow.Flow

interface GettingStartedRepository {
    fun observeDismissed(): Flow<Boolean>

    suspend fun dismiss()
}
