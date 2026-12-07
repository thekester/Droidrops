package com.readrops.app.more

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.Tab
import cafe.adriel.voyager.navigator.tab.TabOptions
import com.readrops.app.BuildConfig
import com.readrops.app.R
import com.readrops.app.account.selection.adaptiveIconPainterResource
import com.readrops.app.more.debug.DebugScreen
import com.readrops.app.more.diagnostics.DiagnosticLogScreen
import com.readrops.app.more.cleanup.ArticleCleanupScreen
import com.readrops.app.more.ContactScreen
import com.readrops.app.more.preferences.PreferencesScreen
import com.readrops.app.util.Preferences
import com.readrops.app.util.components.DropMascot
import com.readrops.app.util.components.IconText
import com.readrops.app.util.components.SelectableIconText
import com.readrops.app.util.extensions.openUrl
import com.readrops.app.util.theme.LargeSpacer
import com.readrops.app.util.theme.MediumSpacer
import com.readrops.app.util.theme.ShortSpacer
import com.readrops.app.util.theme.spacing
import org.koin.core.component.KoinComponent
import com.readrops.db.Database
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object MoreTab : Tab, KoinComponent {

    override val options: TabOptions
        @Composable
        get() = TabOptions(
            index = 4u,
            title = stringResource(R.string.more)
        )


    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val tabNavigator = LocalTabNavigator.current
        val context = LocalContext.current
        val scrollState = rememberScrollState()
        val preferences = remember { getKoin().get<Preferences>() }
        val database = remember { getKoin().get<Database>() }
        val scope = rememberCoroutineScope()
        var showCleanupReminder by remember { mutableStateOf(false) }

        LaunchedEffect(tabNavigator.current) {
            if (tabNavigator.current == MoreTab) {
                val now = System.currentTimeMillis()
                val enabled = preferences.cleanupReminderEnabled.flow.first()
                val lastShown = preferences.cleanupReminderLastShownAt.flow.first()
                val hasLocalArticles = runCatching { database.itemDao().count() > 0 }.getOrDefault(false)

                if (enabled && hasLocalArticles && now - lastShown >= CLEANUP_REMINDER_INTERVAL) {
                    // Record the prompt before showing it, so dismissing it cannot make it appear
                    // again every time the tab recomposes or the app is reopened.
                    preferences.cleanupReminderLastShownAt.write(now)
                    showCleanupReminder = true
                }
            }
        }

        Surface(color = MaterialTheme.colorScheme.background) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .verticalScroll(scrollState)
            ) {
                LargeSpacer()

                Image(
                    painter = adaptiveIconPainterResource(id = R.mipmap.ic_launcher),
                    contentDescription = null,
                    modifier = Modifier.size(64.dp)
                )

                MediumSpacer()

                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )

                ShortSpacer()

                IconText(
                    text = if (BuildConfig.DEBUG) {
                        "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
                    } else {
                        "v${BuildConfig.VERSION_NAME}"
                    },
                    icon = painterResource(id = R.drawable.ic_version),
                    style = MaterialTheme.typography.labelLarge
                )

                ShortSpacer()

                Text(
                    text = stringResource(id = R.string.app_licence),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                ShortSpacer()

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(
                        onClick = { context.openUrl(context.getString(R.string.app_url)) }
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_github),
                            contentDescription = stringResource(R.string.source_code),
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            context.openUrl(
                                context.getString(R.string.changelog_url, BuildConfig.VERSION_NAME)
                            )
                        }
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_changelog),
                            contentDescription = stringResource(R.string.changelog),
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    IconButton(
                        onClick = { context.openUrl(context.getString(R.string.app_issues_url)) }
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_bug_report),
                            contentDescription = stringResource(R.string.report_a_bug)
                        )
                    }
                }

                MediumSpacer()

                SelectableIconText(
                    icon = painterResource(id = R.drawable.ic_settings),
                    text = stringResource(R.string.settings),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal),
                    spacing = MaterialTheme.spacing.largeSpacing,
                    padding = MaterialTheme.spacing.mediumSpacing,
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = { navigator.push(PreferencesScreen()) }
                )

                SelectableIconText(
                    icon = painterResource(id = R.drawable.ic_library),
                    text = stringResource(R.string.cleanup_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal),
                    spacing = MaterialTheme.spacing.largeSpacing,
                    padding = MaterialTheme.spacing.mediumSpacing,
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = { navigator.push(ArticleCleanupScreen()) }
                )

                SelectableIconText(
                    icon = painterResource(id = R.drawable.ic_library),
                    text = stringResource(id = R.string.open_source_libraries),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal),
                    spacing = MaterialTheme.spacing.largeSpacing,
                    padding = MaterialTheme.spacing.mediumSpacing,
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = { navigator.push(AboutLibrariesScreen()) }
                )

                SelectableIconText(
                    icon = painterResource(id = R.drawable.ic_bug_report),
                    text = stringResource(id = R.string.diagnostic_log),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal),
                    spacing = MaterialTheme.spacing.largeSpacing,
                    padding = MaterialTheme.spacing.mediumSpacing,
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = { navigator.push(DiagnosticLogScreen()) }
                )

                SelectableIconText(
                    icon = painterResource(id = R.drawable.ic_open_in_browser),
                    text = stringResource(id = R.string.privacy_policy),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal),
                    spacing = MaterialTheme.spacing.largeSpacing,
                    padding = MaterialTheme.spacing.mediumSpacing,
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = { context.openUrl(context.getString(R.string.privacy_policy_url)) }
                )

                SelectableIconText(
                    icon = painterResource(id = R.drawable.ic_contact_mail),
                    text = stringResource(id = R.string.contact),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal),
                    spacing = MaterialTheme.spacing.largeSpacing,
                    padding = MaterialTheme.spacing.mediumSpacing,
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = { navigator.push(ContactScreen()) }
                )

                if (BuildConfig.DEBUG) {
                    SelectableIconText(
                        icon = painterResource(id = R.drawable.ic_bug),
                        text = "Debug",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal),
                        spacing = MaterialTheme.spacing.largeSpacing,
                        padding = MaterialTheme.spacing.mediumSpacing,
                        tint = MaterialTheme.colorScheme.primary,
                        onClick = { navigator.push(DebugScreen()) }
                    )
                }
            }
        }

        if (showCleanupReminder) {
            AlertDialog(
                onDismissRequest = { showCleanupReminder = false },
                title = { Text(stringResource(R.string.cleanup_reminder_title)) },
                text = {
                    androidx.compose.foundation.layout.Column(
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        DropMascot(Modifier.size(88.dp))
                        Text(
                            text = stringResource(R.string.cleanup_reminder_message),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                        TextButton(onClick = {
                            showCleanupReminder = false
                            scope.launch { preferences.cleanupReminderEnabled.write(false) }
                        }) {
                            Text(stringResource(R.string.cleanup_reminder_disable))
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        showCleanupReminder = false
                        navigator.push(ArticleCleanupScreen())
                    }) {
                        Text(stringResource(R.string.cleanup_reminder_open))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showCleanupReminder = false }) {
                        Text(stringResource(R.string.cleanup_reminder_later))
                    }
                }
            )
        }
    }

    private const val CLEANUP_REMINDER_INTERVAL = 7L * 24 * 60 * 60 * 1000
}
