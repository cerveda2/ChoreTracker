package cz.dcervenka.choretracker.core.data.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import cz.dcervenka.choretracker.core.data.contract.AuthRepository
import cz.dcervenka.choretracker.core.data.contract.ChoreCompletionRepository
import cz.dcervenka.choretracker.core.data.contract.ChoreRepository
import cz.dcervenka.choretracker.core.data.contract.ChoreRequestRepository
import cz.dcervenka.choretracker.core.data.contract.GettingStartedRepository
import cz.dcervenka.choretracker.core.data.contract.HouseholdRepository
import cz.dcervenka.choretracker.core.data.contract.IntroRepository
import cz.dcervenka.choretracker.core.data.contract.InviteNotificationSettingsRepository
import cz.dcervenka.choretracker.core.data.contract.NotificationsBannerRepository
import cz.dcervenka.choretracker.core.data.contract.PushTokenRepository
import cz.dcervenka.choretracker.core.data.contract.ReminderSettingsRepository
import cz.dcervenka.choretracker.core.data.contract.RequestNotificationSettingsRepository
import cz.dcervenka.choretracker.core.data.contract.StatsRepository
import cz.dcervenka.choretracker.core.data.contract.ThemeSettingsRepository
import cz.dcervenka.choretracker.core.data.contract.UpdatePromptRepository
import cz.dcervenka.choretracker.core.data.repository.DataStoreGettingStartedRepository
import cz.dcervenka.choretracker.core.data.repository.DataStoreIntroRepository
import cz.dcervenka.choretracker.core.data.repository.DataStoreInviteNotificationSettingsRepository
import cz.dcervenka.choretracker.core.data.repository.DataStoreNotificationsBannerRepository
import cz.dcervenka.choretracker.core.data.repository.DataStoreReminderSettingsRepository
import cz.dcervenka.choretracker.core.data.repository.DataStoreRequestNotificationSettingsRepository
import cz.dcervenka.choretracker.core.data.repository.DataStoreThemeSettingsRepository
import cz.dcervenka.choretracker.core.data.repository.DataStoreUpdatePromptRepository
import cz.dcervenka.choretracker.core.data.repository.OfflineFirstChoreCompletionRepository
import cz.dcervenka.choretracker.core.data.repository.OfflineFirstChoreRepository
import cz.dcervenka.choretracker.core.data.repository.OfflineFirstChoreRequestRepository
import cz.dcervenka.choretracker.core.data.repository.OfflineFirstHouseholdRepository
import cz.dcervenka.choretracker.core.data.repository.OfflineFirstStatsRepository
import cz.dcervenka.choretracker.core.data.repository.PreviewAwareAuthRepository
import dagger.Binds
import dagger.BindsOptionalOf
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class ReminderSettingsDataStore

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class InviteNotificationSettingsDataStore

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class RequestNotificationSettingsDataStore

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class ThemeSettingsDataStore

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class NotificationsBannerDataStore

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class UpdatePromptDataStore

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class IntroDataStore

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class GettingStartedDataStore

@Suppress("TooManyFunctions")
@Module
@InstallIn(SingletonComponent::class)
abstract class DataRepositoryModule {
    @Binds
    abstract fun bindAuthRepository(impl: PreviewAwareAuthRepository): AuthRepository

    @Binds
    abstract fun bindHouseholdRepository(impl: OfflineFirstHouseholdRepository): HouseholdRepository

    @Binds
    abstract fun bindChoreRepository(impl: OfflineFirstChoreRepository): ChoreRepository

    @Binds
    abstract fun bindChoreRequestRepository(impl: OfflineFirstChoreRequestRepository): ChoreRequestRepository

    @Binds
    abstract fun bindChoreCompletionRepository(
        impl: OfflineFirstChoreCompletionRepository,
    ): ChoreCompletionRepository

    @Binds
    abstract fun bindStatsRepository(impl: OfflineFirstStatsRepository): StatsRepository

    @Binds
    abstract fun bindReminderSettingsRepository(
        impl: DataStoreReminderSettingsRepository,
    ): ReminderSettingsRepository

    @Binds
    abstract fun bindInviteNotificationSettingsRepository(
        impl: DataStoreInviteNotificationSettingsRepository,
    ): InviteNotificationSettingsRepository

    @Binds
    abstract fun bindRequestNotificationSettingsRepository(
        impl: DataStoreRequestNotificationSettingsRepository,
    ): RequestNotificationSettingsRepository

    @Binds
    abstract fun bindThemeSettingsRepository(impl: DataStoreThemeSettingsRepository): ThemeSettingsRepository

    @Binds
    abstract fun bindNotificationsBannerRepository(
        impl: DataStoreNotificationsBannerRepository,
    ): NotificationsBannerRepository

    @Binds
    abstract fun bindUpdatePromptRepository(impl: DataStoreUpdatePromptRepository): UpdatePromptRepository

    @Binds
    abstract fun bindIntroRepository(impl: DataStoreIntroRepository): IntroRepository

    @Binds
    abstract fun bindGettingStartedRepository(impl: DataStoreGettingStartedRepository): GettingStartedRepository

    // Bound by core/notifications; optional so that module stays removable on its own.
    @BindsOptionalOf
    abstract fun optionalPushTokenRepository(): PushTokenRepository

    companion object {
        @Provides
        @Singleton
        @ReminderSettingsDataStore
        fun provideReminderSettingsDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
            PreferenceDataStoreFactory.create(
                produceFile = { context.preferencesDataStoreFile("reminder_settings") },
            )

        @Provides
        @Singleton
        @InviteNotificationSettingsDataStore
        fun provideInviteNotificationSettingsDataStore(
            @ApplicationContext context: Context,
        ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
            produceFile = { context.preferencesDataStoreFile("invite_notification_settings") },
        )

        // Its own file, like the invite toggle, so either one can be removed alone.
        @Provides
        @Singleton
        @RequestNotificationSettingsDataStore
        fun provideRequestNotificationSettingsDataStore(
            @ApplicationContext context: Context,
        ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
            produceFile = { context.preferencesDataStoreFile("request_notification_settings") },
        )

        @Provides
        @Singleton
        @ThemeSettingsDataStore
        fun provideThemeSettingsDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
            PreferenceDataStoreFactory.create(
                produceFile = { context.preferencesDataStoreFile("theme_settings") },
            )

        @Provides
        @Singleton
        @NotificationsBannerDataStore
        fun provideNotificationsBannerDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
            PreferenceDataStoreFactory.create(
                produceFile = { context.preferencesDataStoreFile("notifications_banner") },
            )

        @Provides
        @Singleton
        @UpdatePromptDataStore
        fun provideUpdatePromptDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
            PreferenceDataStoreFactory.create(
                produceFile = { context.preferencesDataStoreFile("update_prompt") },
            )

        @Provides
        @Singleton
        @IntroDataStore
        fun provideIntroDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
            PreferenceDataStoreFactory.create(
                produceFile = { context.preferencesDataStoreFile("intro") },
            )

        @Provides
        @Singleton
        @GettingStartedDataStore
        fun provideGettingStartedDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
            PreferenceDataStoreFactory.create(
                produceFile = { context.preferencesDataStoreFile("getting_started") },
            )
    }
}
