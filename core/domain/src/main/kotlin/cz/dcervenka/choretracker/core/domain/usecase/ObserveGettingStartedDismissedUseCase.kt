package cz.dcervenka.choretracker.core.domain.usecase

import cz.dcervenka.choretracker.core.data.contract.GettingStartedRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class ObserveGettingStartedDismissedUseCase @Inject constructor(
    private val gettingStartedRepository: GettingStartedRepository,
) {
    operator fun invoke(): Flow<Boolean> = gettingStartedRepository.observeDismissed()
}
