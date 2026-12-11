package eu.kanade.tachiyomi.util

import rx.Observable
import ryko.util.lang.awaitSingle

actual suspend fun <T> Observable<T>.awaitSingle(): T = awaitSingle()
