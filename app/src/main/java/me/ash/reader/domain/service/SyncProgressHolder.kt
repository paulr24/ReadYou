package me.ash.reader.domain.service

import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.ash.reader.infrastructure.di.ApplicationScope
import me.ash.reader.infrastructure.di.IODispatcher
import me.ash.reader.infrastructure.rss.ReaderCacheHelper
import timber.log.Timber

sealed interface SyncState {
    data object Idle : SyncState

    data class Syncing(
        val completed: Int = 0,
        val total: Int = 0,
        val newArticles: Int = 0,
        val failedFeeds: Int = 0,
        val currentFeedName: String? = null,
    ) : SyncState {
        val progress: Float?
            get() = if (total > 0) (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
    }

    data class Completed(
        val newArticles: Int = 0,
        val failedFeeds: Int = 0,
        val errorMessage: String? = null,
    ) : SyncState
}

@Singleton
class SyncProgressHolder
@Inject
constructor(
    @ApplicationScope private val applicationScope: CoroutineScope,
    @IODispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    private val _syncState = MutableStateFlow<SyncState>(SyncState.Idle)
    val syncState: StateFlow<SyncState> = _syncState.asStateFlow()

    private val syncMutex = Mutex()
    private var dismissJob: Job? = null

    val isSyncing: Boolean
        get() = _syncState.value is SyncState.Syncing

    fun startSync(total: Int = 0, feedName: String? = null) {
        dismissJob?.cancel()
        _syncState.value = SyncState.Syncing(total = total, currentFeedName = feedName)
    }

    fun updateProgress(
        completed: Int,
        total: Int,
        newArticles: Int,
        failedFeeds: Int,
        currentFeedName: String? = null,
    ) {
        dismissJob?.cancel()
        _syncState.value =
            SyncState.Syncing(
                completed = completed,
                total = total,
                newArticles = newArticles,
                failedFeeds = failedFeeds,
                currentFeedName = currentFeedName,
            )
    }

    fun finishSync(newArticles: Int, failedFeeds: Int = 0, errorMessage: String? = null) {
        dismissJob?.cancel()
        _syncState.value =
            SyncState.Completed(
                newArticles = newArticles,
                failedFeeds = failedFeeds,
                errorMessage = errorMessage,
            )
        dismissJob =
            applicationScope.launch {
                delay(2400L)
                if (_syncState.value is SyncState.Completed) {
                    _syncState.value = SyncState.Idle
                }
            }
    }

    fun launchForegroundSync(
        rssService: RssService,
        accountService: AccountService,
        readerCacheHelper: ReaderCacheHelper,
        workManager: WorkManager,
        feedId: String? = null,
        groupId: String? = null,
    ) {
        if (syncMutex.isLocked) return

        // Set Syncing synchronously on the caller thread so the UI progress bar appears immediately
        startSync()

        applicationScope.launch(ioDispatcher) {
            executeSync(
                rssService = rssService,
                accountId = accountService.getCurrentAccountId(),
                readerCacheHelper = readerCacheHelper,
                workManager = workManager,
                feedId = feedId,
                groupId = groupId,
            )
        }
    }

    suspend fun executeSync(
        rssService: RssService,
        accountId: Int,
        readerCacheHelper: ReaderCacheHelper,
        workManager: WorkManager,
        feedId: String? = null,
        groupId: String? = null,
    ): ListenableWorker.Result =
        syncMutex.withLock {
            if (_syncState.value !is SyncState.Syncing) {
                startSync()
            }
            try {
                val service = rssService.get()
                val result = service.sync(accountId = accountId, feedId = feedId, groupId = groupId)

                runCatching {
                    service.clearKeepArchivedArticles().forEach {
                        readerCacheHelper.deleteCacheFor(articleId = it.id)
                    }
                    workManager
                        .beginUniqueWork(
                            uniqueWorkName = "POST_SYNC_WORK",
                            existingWorkPolicy = ExistingWorkPolicy.KEEP,
                            OneTimeWorkRequestBuilder<ReaderWorker>()
                                .addTag(SyncWorker.READER_TAG)
                                .addTag(SyncWorker.ONETIME_WORK_TAG)
                                .setBackoffCriteria(
                                    backoffPolicy = BackoffPolicy.EXPONENTIAL,
                                    backoffDelay = 30,
                                    timeUnit = TimeUnit.SECONDS,
                                )
                                .build(),
                        )
                        .then(OneTimeWorkRequestBuilder<WidgetUpdateWorker>().build())
                        .enqueue()
                }.onFailure { Timber.e(it, "Post-sync cleanup failed") }

                val current = _syncState.value
                if (current is SyncState.Syncing) {
                    val isFailure = result !is ListenableWorker.Result.Success
                    finishSync(
                        newArticles = current.newArticles,
                        failedFeeds = current.failedFeeds,
                        errorMessage = if (isFailure) "Sync failed" else null,
                    )
                }
                result
            } catch (e: Exception) {
                Timber.e(e, "Sync execution failed")
                finishSync(
                    newArticles = (_syncState.value as? SyncState.Syncing)?.newArticles ?: 0,
                    failedFeeds = (_syncState.value as? SyncState.Syncing)?.failedFeeds ?: 0,
                    errorMessage = e.message ?: "Sync failed",
                )
                ListenableWorker.Result.retry()
            }
        }
}
