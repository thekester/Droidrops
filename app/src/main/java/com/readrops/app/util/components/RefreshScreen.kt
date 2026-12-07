package com.readrops.app.util.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import com.readrops.app.R
import com.readrops.app.util.theme.MediumSpacer
import com.readrops.app.util.theme.VeryShortSpacer
import com.readrops.app.util.theme.spacing

@Composable
fun RefreshScreen(
    currentFeed: String,
    feedCount: Int,
    feedMax: Int
) {
    CenteredColumn {
        RefreshIndicator(
            currentFeed = currentFeed,
            feedCount = feedCount,
            feedMax = feedMax
        )
    }
}

@Composable
fun RefreshIndicator(
    currentFeed: String?,
    feedCount: Int,
    feedMax: Int
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(MaterialTheme.spacing.mediumSpacing)
    ) {
        DropMascot(Modifier.padding(bottom = MaterialTheme.spacing.shortSpacing).size(112.dp))
        if (feedMax > 0) {
            LinearProgressIndicator(
                progress = { feedCount.toFloat() / feedMax.toFloat() }
            )
        } else {
            LinearProgressIndicator()
        }

        VeryShortSpacer()

        Text(
            text = if (feedMax > 0) "${currentFeed.orEmpty()} ($feedCount/$feedMax)"
            else stringResource(R.string.refreshing_articles),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun RefreshBanner(
    currentFeed: String,
    feedCount: Int,
    feedMax: Int,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                text = "$currentFeed ($feedCount/$feedMax)",
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            LinearProgressIndicator(
                progress = { if (feedMax > 0) feedCount.toFloat() / feedMax else 0f },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun RefreshStatusBanner(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                text = stringResource(R.string.refreshing_articles),
                style = MaterialTheme.typography.labelMedium
            )
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun LoadingScreen(
    isRefreshing: Boolean
) {
    CenteredColumn {

        if (isRefreshing) {
            Text(
                text = stringResource(R.string.refreshing_articles),
                style = MaterialTheme.typography.labelLarge
            )

            MediumSpacer()
        }
        CircularProgressIndicator()
    }
}
