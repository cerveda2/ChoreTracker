package cz.dcervenka.choretracker.core.domain.usecase

import cz.dcervenka.choretracker.core.data.contract.IntroRepository
import javax.inject.Inject

class MarkIntroSeenUseCase @Inject constructor(
    private val introRepository: IntroRepository,
) {
    suspend operator fun invoke() = introRepository.markSeen()
}
