package ryko.domain.extension.repo.interactor

import ryko.domain.extension.repo.ExtensionRepoRepository
import ryko.domain.extension.repo.model.ExtensionRepo

class ReplaceExtensionRepo(
    private val extensionRepoRepository: ExtensionRepoRepository
) {
    suspend fun await(repo: ExtensionRepo) {
        extensionRepoRepository.replaceRepository(repo)
    }
}
