package cz.dcervenka.choretracker.core.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import cz.dcervenka.choretracker.core.data.contract.IntroRepository
import cz.dcervenka.choretracker.core.data.di.IntroDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val SEEN_KEY = booleanPreferencesKey("seen")

@Singleton
class DataStoreIntroRepository @Inject constructor(
    @IntroDataStore private val dataStore: DataStore<Preferences>,
) : IntroRepository {

    // Leaving the intro depends on this flag, so a failed write must not keep the user there.
    private val seenThisSession = MutableStateFlow(false)

    override fun observeSeen(): Flow<Boolean> =
        combine(dataStore.safeData, seenThisSession) { preferences, seenNow ->
            seenNow || preferences[SEEN_KEY] ?: false
        }.distinctUntilChanged()

    override suspend fun markSeen() {
        seenThisSession.value = true
        try {
            dataStore.edit { preferences -> preferences[SEEN_KEY] = true }
        } catch (error: IOException) {
            Timber.e(error, "markSeen: write failed")
        }
    }
}
