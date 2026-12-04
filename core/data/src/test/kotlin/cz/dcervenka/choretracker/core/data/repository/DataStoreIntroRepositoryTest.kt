package cz.dcervenka.choretracker.core.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class DataStoreIntroRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `intro stays seen for a new repository on the same store`() = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher()),
            produceFile = { tempFolder.newFile("test.preferences_pb") },
        )
        val repository = DataStoreIntroRepository(dataStore)
        assertThat(repository.observeSeen().first()).isFalse()

        repository.markSeen()

        assertThat(DataStoreIntroRepository(dataStore).observeSeen().first()).isTrue()
    }

    @Test
    fun `intro counts as seen for this session when the store can't be written`() = runTest {
        val dataStore = mockk<DataStore<Preferences>>()
        every { dataStore.data } returns flow { throw IOException("unreadable") }
        coEvery { dataStore.updateData(any()) } throws IOException("disk full")
        val repository = DataStoreIntroRepository(dataStore)

        repository.markSeen()

        assertThat(repository.observeSeen().first()).isTrue()
    }
}
