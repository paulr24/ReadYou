package me.ash.reader.ui.page.home.flow

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.ash.reader.domain.service.SyncState

@Composable
fun SyncProgressBanner(
    syncState: SyncState,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = syncState !is SyncState.Idle,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
        modifier = modifier.fillMaxWidth(),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                when (syncState) {
                    is SyncState.Syncing -> {
                        val targetProgress = syncState.progress
                        if (targetProgress != null && syncState.total > 1) {
                            val animatedProgress by
                                animateFloatAsState(
                                    targetValue = targetProgress,
                                    label = "syncProgress",
                                )
                            LinearProgressIndicator(
                                progress = { animatedProgress },
                                modifier = Modifier.fillMaxWidth().height(3.dp),
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().height(3.dp),
                            )
                        }

                        val statusText =
                            when {
                                syncState.total > 1 ->
                                    "Syncing feeds (${syncState.completed}/${syncState.total})"
                                syncState.total == 1 && !syncState.currentFeedName.isNullOrBlank() ->
                                    "Syncing ${syncState.currentFeedName}..."
                                else -> "Syncing articles..."
                            }

                        Row(
                            modifier =
                                Modifier.fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Sync,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = statusText,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (syncState.newArticles > 0) {
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "+${syncState.newArticles} new",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }

                    is SyncState.Completed -> {
                        val isError = syncState.errorMessage != null
                        val statusText =
                            when {
                                isError -> "Sync failed: ${syncState.errorMessage}"
                                syncState.newArticles > 0 -> {
                                    val base =
                                        if (syncState.newArticles == 1) "1 new article"
                                        else "${syncState.newArticles} new articles"
                                    if (syncState.failedFeeds > 0)
                                        "$base (${syncState.failedFeeds} failed)"
                                    else base
                                }
                                syncState.failedFeeds > 0 -> {
                                    val unit = if (syncState.failedFeeds == 1) "feed" else "feeds"
                                    "Up to date (${syncState.failedFeeds} $unit failed)"
                                }
                                else -> "Up to date"
                            }

                        LinearProgressIndicator(
                            progress = { 1f },
                            color =
                                if (isError) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth().height(3.dp),
                        )

                        Row(
                            modifier =
                                Modifier.fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector =
                                    if (isError) Icons.Rounded.ErrorOutline
                                    else Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint =
                                    if (isError) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelMedium,
                                color =
                                    if (isError) MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    SyncState.Idle -> {}
                }
            }
        }
    }
}
