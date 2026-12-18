package app.plainoss.suntracker.ui.map

import app.plainoss.suntracker.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import app.plainoss.suntracker.state.SunUiState
import app.plainoss.suntracker.state.LocatingStatus
import app.plainoss.suntracker.SunUiActions
import app.plainoss.suntracker.geo.GeoPoint
import app.plainoss.suntracker.state.Place
import app.plainoss.suntracker.state.PlaceSource
import app.plainoss.suntracker.ui.components.AppIcons
import app.plainoss.suntracker.ui.components.PreviewActions
import app.plainoss.suntracker.ui.i18n.noResultsMessage
import app.plainoss.suntracker.ui.theme.SunTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val UNDO_WINDOW_MILLIS = 6_000L

/** Full-height sheet to search places, use the device location, or pick a favorite or recent. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationSearchSheet(
    ui: SunUiState,
    actions: SunUiActions,
    onRequestLocationPermission: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        LocationSearchContent(ui, actions, onRequestLocationPermission, onPlaceChosen = close, modifier = Modifier.fillMaxHeight())
    }
}

/** The sheet's content, separate from the sheet so it can be previewed and tested directly. */
@Composable
fun LocationSearchContent(
    ui: SunUiState,
    actions: SunUiActions,
    onRequestLocationPermission: () -> Unit,
    onPlaceChosen: () -> Unit,
    modifier: Modifier = Modifier,
    focusOnStart: Boolean = true,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var state by remember { mutableStateOf<SearchState>(SearchState.Idle) }
    var loading by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var immediate by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var pendingRemoval by remember { mutableStateOf<Place?>(null) }
    var undoJob by remember { mutableStateOf<Job?>(null) }
    val undoLabel = stringResource(R.string.place_undo)

    DisposableEffect(actions) {
        onDispose {
            undoJob?.cancel()
            pendingRemoval?.let(actions::removeRecent)
        }
    }

    fun requestRemoveRecent(place: Place) {
        undoJob?.cancel()
        pendingRemoval?.takeIf { it.key != place.key }?.let(actions::removeRecent)
        pendingRemoval = place
        val message = resources.getString(R.string.place_removed_recent, place.name)
        undoJob = scope.launch {
            val result = withTimeoutOrNull(UNDO_WINDOW_MILLIS) {
                snackbar.showSnackbar(message = message, actionLabel = undoLabel, duration = SnackbarDuration.Indefinite)
            }
            if (result == SnackbarResult.ActionPerformed) {
                pendingRemoval = null
            } else {
                snackbar.currentSnackbarData?.dismiss()
                pendingRemoval?.let(actions::removeRecent)
                pendingRemoval = null
            }
        }
    }

    LaunchedEffect(query, attempt) {
        val text = SearchModel.searchable(query)
        if (text == null) {
            state = SearchState.Idle
            return@LaunchedEffect
        }
        if (!immediate) delay(SearchModel.DEBOUNCE_MILLIS)
        immediate = false
        // Earlier results stay visible while the next search runs.
        loading = true
        try {
            state = actions.search(text).let {
                if (it.isEmpty()) SearchState.NoResults(text, SearchModel.noResultsKind(text, ui.canSearchAddresses))
                else SearchState.Results(it)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            state = SearchState.Failed(text)
        } finally {
            loading = false
        }
    }
    if (focusOnStart) LaunchedEffect(Unit) { focus.requestFocus() }
    val markLocationRequest = rememberDeviceLocationCloser(ui, onPlaceChosen)
    Box(modifier.fillMaxWidth().imePadding()) {
        Column(Modifier.fillMaxSize()) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text(stringResource(if (ui.canSearchAddresses) R.string.place_search_hint else R.string.place_search_hint_coordinates)) },
                leadingIcon = { Icon(AppIcons.Search, contentDescription = null) },
                trailingIcon = {
                    when {
                        loading -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        query.isNotEmpty() -> IconButton(onClick = { query = "" }) { Icon(AppIcons.Close, contentDescription = stringResource(R.string.place_clear_search)) }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    keyboard?.hide()
                    immediate = true
                    attempt++
                }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .focusRequester(focus)
                    .testTag("search_field"),
            )
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                item {
                    UseMyLocationRow(ui.locating) {
                        markLocationRequest()
                        onRequestLocationPermission()
                    }
                }
                if (!ui.canSearchAddresses) item { Notice(stringResource(R.string.place_search_unavailable)) }
                val select = { place: Place, source: PlaceSource ->
                    actions.selectPlace(place, source)
                    onPlaceChosen()
                }
                when (val s = state) {
                    SearchState.Idle -> savedPlaces(ui, actions, pendingRemoval, ::requestRemoveRecent, select)
                    is SearchState.Results -> {
                        item { SectionHeader(stringResource(R.string.place_results)) }
                        itemsIndexed(s.places, key = { _, p -> "result-${p.key}" }) { i, place ->
                            PlaceRow(
                                place = place,
                                date = ui.sun.date,
                                icon = AppIcons.Pin,
                                isFavorite = ui.favorites.any { it.key == place.key },
                                onClick = { select(place, PlaceSource.Search) },
                                onToggleFavorite = { actions.toggleFavorite(place) },
                                modifier = Modifier.testTag("search_result_$i"),
                            )
                        }
                    }
                    is SearchState.NoResults -> item {
                        Notice(stringResource(SearchModel.noResultsMessage(s.query, ui.canSearchAddresses), s.query.trim())) {
                            TextButton(
                                onClick = { query = "" },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("clear_search_button"),
                            ) {
                                Text(stringResource(R.string.place_clear_search))
                            }
                        }
                    }
                    is SearchState.Failed -> item {
                        Notice(stringResource(R.string.place_search_failed)) {
                            TextButton(onClick = { immediate = true; attempt++ }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.place_try_again))
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp))
    }
}

/**
 * Closes the sheet once a location requested from here arrives. Returns the callback that
 * marks the request.
 */
@Composable
private fun rememberDeviceLocationCloser(ui: SunUiState, onPlaceChosen: () -> Unit): () -> Unit {
    var requestedFrom by remember { mutableStateOf<Place?>(null) }
    var sawLocating by remember { mutableStateOf(false) }
    LaunchedEffect(ui.locating, ui.sun.place, ui.sun.placeSource) {
        val from = requestedFrom ?: return@LaunchedEffect
        if (ui.locating == LocatingStatus.Locating) sawLocating = true
        val arrived = ui.sun.placeSource == PlaceSource.Device && ui.locating == LocatingStatus.Idle &&
            (ui.sun.place != from || sawLocating)
        if (arrived) {
            requestedFrom = null
            onPlaceChosen()
        }
    }
    return {
        requestedFrom = ui.sun.place
        sawLocating = false
    }
}

private fun LazyListScope.savedPlaces(
    ui: SunUiState,
    actions: SunUiActions,
    pendingRemoval: Place?,
    onRequestRemove: (Place) -> Unit,
    select: (Place, PlaceSource) -> Unit,
) {
    val visibleRecents = ui.recents.filterNot { it.key == pendingRemoval?.key }
    if (ui.favorites.isEmpty() && visibleRecents.isEmpty()) {
        item { Notice(stringResource(R.string.place_saved_empty)) }
        return
    }
    if (ui.favorites.isNotEmpty()) {
        item { SectionHeader(stringResource(R.string.place_favorites)) }
        itemsIndexed(ui.favorites, key = { _, p -> "favorite-${p.key}" }) { _, place ->
            PlaceRow(
                place = place,
                date = ui.sun.date,
                icon = AppIcons.Star,
                isFavorite = true,
                onClick = { select(place, PlaceSource.Saved) },
                onToggleFavorite = { actions.toggleFavorite(place) },
            )
        }
    }
    if (visibleRecents.isNotEmpty()) {
        item { SectionHeader(stringResource(R.string.place_recent)) }
        itemsIndexed(visibleRecents, key = { _, p -> "recent-${p.key}" }) { _, place ->
            PlaceRow(
                place = place,
                date = ui.sun.date,
                icon = AppIcons.History,
                isFavorite = ui.favorites.any { it.key == place.key },
                onClick = { select(place, PlaceSource.Saved) },
                onToggleFavorite = { actions.toggleFavorite(place) },
                onRemove = { onRequestRemove(place) },
            )
        }
    }
}

@Composable
private fun UseMyLocationRow(locating: LocatingStatus, onClick: () -> Unit) {
    val busy = locating == LocatingStatus.Locating
    ListItem(
        modifier = Modifier
            .testTag("use_my_location")
            .padding(top = 8.dp)
            .clickable(enabled = !busy, onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(AppIcons.MyLocation, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        headlineContent = { Text(stringResource(R.string.place_use_my_location)) },
        supportingContent = {
            Text(
                stringResource(
                    when (locating) {
                        LocatingStatus.Locating -> R.string.place_locating
                        LocatingStatus.PermissionMissing -> R.string.place_location_permission_missing
                        LocatingStatus.Disabled -> R.string.place_location_disabled
                        LocatingStatus.Unavailable -> R.string.place_location_unavailable
                        LocatingStatus.Idle -> R.string.place_location_idle
                    },
                ),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        },
        trailingContent = if (busy) {
            { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) }
        } else {
            null
        },
    )
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

@Composable
private fun Notice(text: String, action: (@Composable () -> Unit)? = null) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            action?.invoke()
        }
    }
}

@Preview(showBackground = true, heightDp = 640)
@Composable
private fun LocationSearchContentPreview() {
    val munich = Place("Munich", "Marienplatz, Bavaria, Germany", GeoPoint(48.1374, 11.5755), "Europe/Berlin")
    val tromso = Place("Tromsø", "Troms, Norway", GeoPoint(69.6492, 18.9553), "Europe/Oslo")
    val sydney = Place("Sydney", "New South Wales, Australia", GeoPoint(-33.8568, 151.2153), "Australia/Sydney")
    val ui = SunUiState(sun = previewSun(), recents = listOf(tromso, munich), favorites = listOf(sydney), ready = true)
    SunTheme(dark = false) {
        Surface {
            LocationSearchContent(ui, PreviewActions, onRequestLocationPermission = {}, onPlaceChosen = {}, focusOnStart = false)
        }
    }
}

/** No-op actions for previews. */

