package com.readrops.app.more

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import com.readrops.app.R
import com.readrops.app.util.components.AndroidScreen
import com.readrops.app.util.extensions.openUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private data class OpenSourceLibrary(
    val id: String,
    val group: String,
    val artifact: String,
    val name: String,
    val version: String,
    val description: String,
    val developer: String,
    val website: String,
    val licenses: List<String>,
    val role: LibraryRole
)

private enum class LibraryRole(val stringId: Int) {
    Compose(R.string.library_purpose_compose),
    Storage(R.string.library_purpose_storage),
    Paging(R.string.library_purpose_paging),
    Networking(R.string.library_purpose_network),
    Images(R.string.library_purpose_images),
    BackgroundWork(R.string.library_purpose_background),
    Navigation(R.string.library_purpose_navigation),
    DependencyInjection(R.string.library_purpose_di),
    Html(R.string.library_purpose_html),
    Sync(R.string.library_purpose_sync),
    Json(R.string.library_purpose_json),
    Licenses(R.string.library_purpose_licenses),
    Lifecycle(R.string.library_purpose_lifecycle),
    WebView(R.string.library_purpose_webview),
    Material(R.string.library_purpose_material),
    Preferences(R.string.library_purpose_preferences),
    Generic(R.string.library_purpose_generic)
}

class AboutLibrariesScreen : AndroidScreen() {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val context = LocalContext.current
        val libraries by produceState(initialValue = emptyList<OpenSourceLibrary>()) {
            value = withContext(Dispatchers.IO) {
                context.resources.openRawResource(R.raw.aboutlibraries)
                    .bufferedReader()
                    .use { parseOpenSourceLibraries(it.readText()) }
            }
        }
        val navigator = LocalNavigator.currentOrThrow
        val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
        val snackbarHostState = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        var selectedLibrary by remember { mutableStateOf<OpenSourceLibrary?>(null) }
        var searchQuery by rememberSaveable { mutableStateOf("") }
        val sbomLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument(SbomExporter.MIME_TYPE)
        ) { uri: Uri? ->
            if (uri != null) {
                scope.launch {
                    runCatching {
                        val sbom = withContext(Dispatchers.IO) {
                            context.resources.openRawResource(R.raw.aboutlibraries)
                                .bufferedReader()
                                .use { SbomExporter.fromAboutLibrariesJson(it.readText(), context) }
                        }
                        withContext(Dispatchers.IO) {
                            context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                                it.write(sbom)
                            } ?: error("Could not open the selected file")
                        }
                    }.onSuccess {
                        snackbarHostState.showSnackbar(context.getString(R.string.sbom_export_success))
                    }.onFailure {
                        snackbarHostState.showSnackbar(context.getString(R.string.sbom_export_error))
                    }
                }
            }
        }

        selectedLibrary?.let { library ->
            LibraryDetailsDialog(
                library = library,
                onDismiss = { selectedLibrary = null },
                onOpenWebsite = {
                    selectedLibrary = null
                    library.website.takeIf(String::isNotBlank)?.let(context::openUrl)
                }
            )
        }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = { Text(text = stringResource(R.string.open_source_libraries)) },
                    navigationIcon = {
                        IconButton(onClick = { navigator.pop() }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Default.ArrowBack,
                                contentDescription = stringResource(R.string.back)
                            )
                        }
                    },
                    scrollBehavior = scrollBehavior
                )
            }
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
            ) {
                Text(
                    text = stringResource(R.string.libraries_purpose_description),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text(stringResource(R.string.library_search)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                )
                val filteredLibraries = libraries.filter { library ->
                    searchQuery.isBlank() || listOf(library.name, library.artifact, library.group)
                        .any { it.contains(searchQuery, ignoreCase = true) }
                }
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    items(filteredLibraries, key = { it.id }) { library ->
                        LibraryRow(library = library, onClick = { selectedLibrary = library })
                    }
                }
                Button(
                    onClick = { sbomLauncher.launch("droidrops-sbom.json") },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(stringResource(R.string.download_sbom))
                }
            }
        }
    }
}

@Composable
private fun LibraryRow(library: OpenSourceLibrary, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = library.name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(8.dp))
            Text(library.version, style = MaterialTheme.typography.bodySmall)
        }
        if (library.developer.isNotBlank()) {
            Text(
                text = library.developer,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (library.licenses.isNotEmpty()) {
            AssistChip(
                onClick = onClick,
                label = { Text(library.licenses.first()) },
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
    HorizontalDivider()
}

@Composable
private fun LibraryDetailsDialog(
    library: OpenSourceLibrary,
    onDismiss: () -> Unit,
    onOpenWebsite: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(library.name) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                DetailSection(stringResource(R.string.library_details_version), library.version)
                if (library.developer.isNotBlank()) {
                    DetailSection(stringResource(R.string.library_details_developer), library.developer)
                }
                DetailSection(
                    stringResource(R.string.library_details_how_used),
                    stringResource(library.role.stringId)
                )
                if (library.description.isNotBlank()) {
                    DetailSection(stringResource(R.string.library_details_about), library.description)
                }
                DetailSection(
                    stringResource(R.string.library_details_license),
                    library.licenses.ifEmpty { listOf(stringResource(R.string.license_not_specified)) }
                        .joinToString()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
        dismissButton = {
            if (library.website.isNotBlank()) {
                TextButton(onClick = onOpenWebsite) {
                    Text(stringResource(R.string.library_details_website))
                }
            }
        }
    )
}

@Composable
private fun DetailSection(title: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun parseOpenSourceLibraries(json: String): List<OpenSourceLibrary> {
    val root = JSONObject(json)
    val libraries = root.optJSONArray("libraries") ?: return emptyList()
    val licenseCatalog = root.optJSONObject("licenses")
    val result = ArrayList<OpenSourceLibrary>(libraries.length())

    for (index in 0 until libraries.length()) {
        val library = libraries.optJSONObject(index) ?: continue
        val id = library.optString("uniqueId")
        val coordinates = id.split(':', limit = 2)
        val group = coordinates.getOrNull(0).orEmpty()
        val artifact = coordinates.getOrNull(1).orEmpty()
        val licenseArray = library.optJSONArray("licenses")
        val licenseIds = buildList {
            if (licenseArray != null) {
                for (licenseIndex in 0 until licenseArray.length()) {
                    val licenseId = licenseArray.optString(licenseIndex)
                    if (licenseId.isNotBlank()) {
                        val licenseName = licenseCatalog?.optJSONObject(licenseId)?.optString("name")
                            ?.takeIf(String::isNotBlank)
                        add(if (licenseName == null) licenseId else "$licenseName ($licenseId)")
                    }
                }
            }
        }
        val organization = library.optJSONObject("organization")?.optString("name").orEmpty()
        val developers = library.optJSONArray("developers")
        val developer = organization.ifBlank {
            developers?.optJSONObject(0)?.optString("name").orEmpty()
        }

        result += OpenSourceLibrary(
            id = id.ifBlank { "$group:$artifact:$index" },
            group = group,
            artifact = artifact,
            name = library.optString("name").ifBlank { artifact },
            version = library.optString("artifactVersion"),
            description = library.optString("description"),
            developer = developer,
            website = library.optString("website"),
            licenses = licenseIds,
            role = roleFor(group, artifact)
        )
    }
    return result.sortedBy { it.name.lowercase() }
}

private fun roleFor(group: String, artifact: String): LibraryRole = when {
    artifact.contains("room", ignoreCase = true) || group.contains("sqlite", ignoreCase = true) -> LibraryRole.Storage
    group.startsWith("androidx.paging") -> LibraryRole.Paging
    group.startsWith("androidx.compose") || artifact.contains("compose", ignoreCase = true) -> LibraryRole.Compose
    group.startsWith("com.squareup.okhttp3") || group.startsWith("com.squareup.retrofit2") -> LibraryRole.Networking
    group.startsWith("io.coil-kt") -> LibraryRole.Images
    group.startsWith("org.jetbrains.kotlinx") && artifact.contains("coroutines") -> LibraryRole.BackgroundWork
    group.startsWith("cafe.adriel.voyager") -> LibraryRole.Navigation
    group.startsWith("io.insert-koin") -> LibraryRole.DependencyInjection
    group == "org.jsoup" -> LibraryRole.Html
    group == "org.decsync" -> LibraryRole.Sync
    group.contains("moshi") || artifact.contains("serialization") -> LibraryRole.Json
    group.startsWith("com.mikepenz.aboutlibraries") -> LibraryRole.Licenses
    group.startsWith("androidx.lifecycle") || artifact.contains("lifecycle") -> LibraryRole.Lifecycle
    group.startsWith("androidx.webkit") || artifact.contains("webview") -> LibraryRole.WebView
    group == "com.google.android.material" -> LibraryRole.Material
    group.contains("datastore") || artifact.contains("preferences") -> LibraryRole.Preferences
    else -> LibraryRole.Generic
}
