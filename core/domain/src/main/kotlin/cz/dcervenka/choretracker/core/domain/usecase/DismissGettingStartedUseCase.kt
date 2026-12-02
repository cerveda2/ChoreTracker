package cz.dcervenka.choretracker.core.domain.usecase

import cz.dcervenka.choretracker.core.data.contract.GettingStartedRepository
import javax.inject.Inject

class DismissGettingStartedUseCase @Inject constructor(
    private val gettingStartedRepository: GettingStartedRepository,
) {
    suspend operator fun invoke() = gettingStartedRepository.dismiss()
}
