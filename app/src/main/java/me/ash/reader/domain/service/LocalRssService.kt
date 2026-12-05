package me.ash.reader.domain.service

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Date
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import me.ash.reader.domain.data.SyncLogger
import me.ash.reader.domain.model.account.AccountType
import me.ash.reader.domain.model.feed.Feed
import me.ash.reader.domain.model.feed.FeedWithArticle
import me.ash.reader.domain.repository.ArticleDao
import me.ash.reader.domain.repository.FeedDao
import me.ash.reader.domain.repository.GroupDao
import me.ash.reader.infrastructure.android.NotificationHelper
import me.ash.reader.infrastructure.di.DefaultDispatcher
import me.ash.reader.infrastructure.di.IODispatcher
import me.ash.reader.infrastructure.rss.RssHelper
import timber.log.Timber

private const val TAG = "LocalRssService"

class LocalRssService
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val articleDao: ArticleDao,
    private val feedDao: FeedDao,
    private val rssHelper: RssHelper,
    private val notificationHelper: NotificationHelper,
    private val groupDao: GroupDao,
    @IODispatcher private val ioDispatcher: CoroutineDispatcher,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
    private val workManager: WorkManager,
    private val accountService: AccountService,
    private val syncLogger: SyncLogger,
    private val syncProgressHolder: SyncProgressHolder,
) :
    AbstractRssRepository(
        articleDao,
        groupDao,
        feedDao,
        workManager,
        rssHelper,
        notificationHelper,
        ioDispatcher,
        defaultDispatcher,
        accountService,
    ) {

    override suspend fun sync(
        accountId: Int,
        feedId: String?,
        groupId: String?
    ): ListenableWorker.Result = supervisorScope {
        return@supervisorScope runCatching {
            val preTime = System.currentTimeMillis()
            val preDate = Date(preTime)
            val currentAccount = accountService.getAccountById(accountId)!!
            require(currentAccount.type.id == AccountType.Local.id) {
                "Account type is invalid"
            }
            val semaphore = Semaphore(16)

            val feedsToSync =
                when {
                    feedId != null -> listOfNotNull(feedDao.queryById(feedId))
                    groupId != null -> feedDao.queryByGroupId(accountId, groupId)
                    else -> feedDao.queryAll(accountId)
                }

            val totalFeeds = feedsToSync.size
            val completedCount = AtomicInteger(0)
            val newArticlesCount = AtomicInteger(0)
            val failedFeedsCount = AtomicInteger(0)
            syncProgressHolder.startSync(
                total = totalFeeds,
                feedName = feedsToSync.singleOrNull()?.name,
            )

            feedsToSync
                .mapIndexed { _, currentFeed ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            try {
                                withTimeout(15_000L) {
                                    val archivedArticles =
                                        feedDao
                                            .queryArchivedArticles(currentFeed.id)
                                            .map { it.link }
                                            .toSet()
                                    val fetchedFeed = syncFeed(currentFeed, preDate)
                                    val fetchedArticles =
                                        fetchedFeed.articles.filterNot {
                                            archivedArticles.contains(it.link)
                                        }

                                    val newArticles =
                                        articleDao.insertListIfNotExist(
                                            articles = fetchedArticles,
                                            feed = currentFeed,
                                        )
                                    if (newArticles.isNotEmpty()) {
                                        newArticlesCount.addAndGet(newArticles.size)
                                    }
                                    if (currentFeed.isNotification && newArticles.isNotEmpty()) {
                                        notificationHelper.notify(
                                            fetchedFeed.copy(articles = newArticles, feed = currentFeed)
                                        )
                                    }
                                }
                                if (currentFeed.icon == null) {
                                    withTimeoutOrNull(4_000L) {
                                        val iconLink = rssHelper.queryRssIconLink(currentFeed.url)
                                        if (iconLink != null) {
                                            rssHelper.saveRssIcon(feedDao, currentFeed, iconLink)
                                        }
                                    }
                                }
                            } catch (e: Exception) {
                                failedFeedsCount.incrementAndGet()
                                Timber.tag(TAG).e(e, "Failed to sync feed: ${currentFeed.name}")
                                syncLogger.log(e)
                            } finally {
                                val done = completedCount.incrementAndGet()
                                syncProgressHolder.updateProgress(
                                    completed = done,
                                    total = totalFeeds,
                                    newArticles = newArticlesCount.get(),
                                    failedFeeds = failedFeedsCount.get(),
                                    currentFeedName = currentFeed.name,
                                )
                            }
                        }
                    }
                }
                .awaitAll()

            Timber.tag("RlOG").i("onCompletion: ${System.currentTimeMillis() - preTime}")
            accountService.update(currentAccount.copy(updateAt = Date()))
            ListenableWorker.Result.success()
        }
            .onFailure { syncLogger.log(it) }
            .getOrNull() ?: ListenableWorker.Result.retry()
    }

    private suspend fun syncFeed(feed: Feed, preDate: Date = Date()): FeedWithArticle {
        val articles = rssHelper.queryRssXmlResult(feed, "", preDate).getOrThrow()
        return FeedWithArticle(
            feed = feed.copy(isNotification = feed.isNotification && articles.isNotEmpty()),
            articles = articles,
        )
    }
}
