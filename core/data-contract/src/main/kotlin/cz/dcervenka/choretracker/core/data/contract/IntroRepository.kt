package cz.dcervenka.choretracker.core.data.contract

import kotlinx.coroutines.flow.Flow

interface IntroRepository {
    fun observeSeen(): Flow<Boolean>

    suspend fun markSeen()
}
