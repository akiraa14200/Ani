package ryko.core.di

import org.koin.dsl.module
import ryko.data.category.CategoryRepositoryImpl
import ryko.data.chapter.ChapterRepositoryImpl
import ryko.data.extension.repo.ExtensionRepoRepositoryImpl
import ryko.data.history.HistoryRepositoryImpl
import ryko.data.library.custom.CustomMangaRepositoryImpl
import ryko.data.manga.ExcludedScanlatorsRepositoryImpl
import ryko.data.manga.MangaRepositoryImpl
import ryko.data.source.browse.filter.SavedSearchRepositoryImpl
import ryko.data.track.TrackRepositoryImpl
import ryko.domain.category.CategoryRepository
import ryko.domain.category.interactor.DeleteCategories
import ryko.domain.category.interactor.GetCategories
import ryko.domain.category.interactor.InsertCategories
import ryko.domain.category.interactor.SetMangaCategories
import ryko.domain.category.interactor.UpdateCategories
import ryko.domain.chapter.ChapterRepository
import ryko.domain.chapter.interactor.DeleteChapter
import ryko.domain.chapter.interactor.GetAvailableScanlators
import ryko.domain.chapter.interactor.GetChapter
import ryko.domain.chapter.interactor.InsertChapter
import ryko.domain.chapter.interactor.UpdateChapter
import ryko.domain.extension.interactor.TrustExtension
import ryko.domain.extension.repo.ExtensionRepoRepository
import ryko.domain.extension.repo.interactor.CreateExtensionRepo
import ryko.domain.extension.repo.interactor.DeleteExtensionRepo
import ryko.domain.extension.repo.interactor.GetExtensionRepo
import ryko.domain.extension.repo.interactor.GetExtensionRepoCount
import ryko.domain.extension.repo.interactor.ReplaceExtensionRepo
import ryko.domain.extension.repo.interactor.UpdateExtensionRepo
import ryko.domain.history.HistoryRepository
import ryko.domain.history.interactor.GetHistory
import ryko.domain.history.interactor.UpsertHistory
import ryko.domain.library.custom.CustomMangaRepository
import ryko.domain.library.custom.interactor.CreateCustomManga
import ryko.domain.library.custom.interactor.DeleteCustomManga
import ryko.domain.library.custom.interactor.GetCustomManga
import ryko.domain.library.custom.interactor.RelinkCustomManga
import ryko.domain.manga.ExcludedScanlatorsRepository
import ryko.domain.manga.MangaRepository
import ryko.domain.manga.interactor.GetExcludedScanlators
import ryko.domain.manga.interactor.GetLibraryManga
import ryko.domain.manga.interactor.GetManga
import ryko.domain.manga.interactor.InsertManga
import ryko.domain.manga.interactor.UpdateManga
import ryko.domain.manga.interactor.SetExcludedScanlators
import ryko.domain.recents.interactor.GetRecents
import ryko.domain.source.browse.filter.FilterSerializer
import ryko.domain.source.browse.filter.SavedSearchRepository
import ryko.domain.source.browse.filter.interactor.DeleteSavedSearch
import ryko.domain.source.browse.filter.interactor.GetSavedSearch
import ryko.domain.source.browse.filter.interactor.InsertSavedSearch
import ryko.domain.track.TrackRepository
import ryko.domain.track.interactor.DeleteTrack
import ryko.domain.track.interactor.GetTrack
import ryko.domain.track.interactor.InsertTrack

fun domainModule() = module {
    factory { TrustExtension(get(), get()) }

    single<CategoryRepository> { CategoryRepositoryImpl(get()) }
    factory { DeleteCategories(get()) }
    factory { GetCategories(get()) }
    factory { InsertCategories(get()) }
    factory { UpdateCategories(get()) }

    single<ExtensionRepoRepository> { ExtensionRepoRepositoryImpl(get()) }
    factory { CreateExtensionRepo(get()) }
    factory { DeleteExtensionRepo(get()) }
    factory { GetExtensionRepo(get()) }
    factory { GetExtensionRepoCount(get()) }
    factory { ReplaceExtensionRepo(get()) }
    factory { UpdateExtensionRepo(get(), get()) }

    single<CustomMangaRepository> { CustomMangaRepositoryImpl(get()) }
    factory { CreateCustomManga(get()) }
    factory { DeleteCustomManga(get()) }
    factory { GetCustomManga(get()) }
    factory { RelinkCustomManga(get()) }

    single<MangaRepository> { MangaRepositoryImpl(get()) }
    factory { GetManga(get()) }
    factory { GetLibraryManga(get()) }
    factory { InsertManga(get()) }
    factory { UpdateManga(get()) }

    single<ExcludedScanlatorsRepository> { ExcludedScanlatorsRepositoryImpl(get()) }
    factory { GetExcludedScanlators(get()) }
    factory { SetExcludedScanlators(get()) }

    factory { SetMangaCategories(get()) }

    single<ChapterRepository> { ChapterRepositoryImpl(get()) }
    factory { DeleteChapter(get()) }
    factory { GetAvailableScanlators(get()) }
    factory { GetChapter(get()) }
    factory { InsertChapter(get()) }
    factory { UpdateChapter(get()) }

    single<HistoryRepository> { HistoryRepositoryImpl(get()) }
    factory { GetHistory(get()) }
    factory { UpsertHistory(get()) }

    factory { GetRecents(get(), get()) }

    single<TrackRepository> { TrackRepositoryImpl(get()) }
    factory { DeleteTrack(get()) }
    factory { GetTrack(get()) }
    factory { InsertTrack(get()) }

    single<SavedSearchRepository> { SavedSearchRepositoryImpl(get()) }
    factory { DeleteSavedSearch(get()) }
    factory { GetSavedSearch(get()) }
    factory { InsertSavedSearch(get()) }
    factory { FilterSerializer() }
}
