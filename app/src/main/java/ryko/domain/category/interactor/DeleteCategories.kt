package ryko.domain.category.interactor

import eu.kanade.tachiyomi.data.database.models.Category
import ryko.domain.category.CategoryRepository
import ryko.domain.category.models.CategoryUpdate

class DeleteCategories(
    private val categoryRepository: CategoryRepository,
) {
//    suspend fun await(updates: List<Int>) =
    suspend fun awaitOne(id: Long) = categoryRepository.delete(id)
}
