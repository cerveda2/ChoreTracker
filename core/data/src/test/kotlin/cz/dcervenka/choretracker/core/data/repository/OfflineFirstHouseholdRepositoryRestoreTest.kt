package cz.dcervenka.choretracker.core.data.repository

import com.google.common.truth.Truth.assertThat
import cz.dcervenka.choretracker.core.common.AppResult
import cz.dcervenka.choretracker.core.data.contract.AuthRepository
import cz.dcervenka.choretracker.core.data.contract.SyncRepository
import cz.dcervenka.choretracker.core.database.dao.HouseholdDao
import cz.dcervenka.choretracker.core.model.auth.AppUser
import cz.dcervenka.choretracker.core.model.auth.AuthState
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

class OfflineFirstHouseholdRepositoryRestoreTest {

    @Test
    fun `a restore finishes after the screen that started it closes`() = runTest {
        val fetched = CompletableDeferred<Unit>()
        val authRepository = mockk<AuthRepository> {
            every { authState } returns MutableStateFlow(
                AuthState.Authenticated(AppUser(id = "user-1", email = "dana@example.com", displayName = "Dana")),
            )
        }
        val householdDao = mockk<HouseholdDao> {
            coEvery { getCurrentHouseholdForUser("user-1") } returns null
            every { observeHouseholdForUser("user-1") } returns MutableStateFlow(null)
        }
        val syncRepository = mockk<SyncRepository> {
            coEvery { syncPendingOperations() } returns AppResult.Success(Unit)
            coEvery { restoreHouseholdForUser("user-1") } coAnswers {
                fetched.await()
                AppResult.Success(true)
            }
        }
        val repository = OfflineFirstHouseholdRepository(
            householdDao = householdDao,
            memberDao = mockk(),
            inviteDao = mockk(),
            pendingSyncOperationDao = mockk(),
            authRepository = authRepository,
            syncRepository = syncRepository,
            database = mockk(),
            reminderSettingsRepository = mockk(),
            scope = backgroundScope,
        )
        val screen = launch { repository.observeCurrentHousehold().collect() }
        runCurrent()
        assertThat(repository.observeRestoreStatus().first().isRestoring).isTrue()

        screen.cancelAndJoin()
        fetched.complete(Unit)
        runCurrent()

        assertThat(repository.observeRestoreStatus().first().isRestoring).isFalse()
    }
}
