package cz.dcervenka.choretracker.feature.chores.impl.navigation

import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import cz.dcervenka.choretracker.feature.chores.impl.screen.ChoresScreen
import cz.dcervenka.choretracker.feature.chores.impl.viewmodel.ChoresViewModel

fun NavGraphBuilder.choresScreen() {
    composable(route = ChoresDestination.route) { backStackEntry ->
        val viewModel: ChoresViewModel = hiltViewModel()
        val uiState = viewModel.uiState.collectAsStateWithLifecycle()
        val editChoreId by backStackEntry.savedStateHandle
            .getStateFlow<String?>(ChoresDestination.editChoreIdKey, null)
            .collectAsStateWithLifecycle()

        ChoresScreen(
            uiState = uiState.value,
            onIntent = viewModel::dispatch,
            undoEvents = viewModel.undoEvents,
            events = viewModel.events,
            editChoreId = editChoreId,
            onEditChoreOpened = { backStackEntry.savedStateHandle[ChoresDestination.editChoreIdKey] = null },
        )
    }
}

// Call once the Chores tab is showing. Not a route argument, since switching tabs restores the tab's saved entry.
fun NavHostController.openChoreEditor(choreId: String) {
    getBackStackEntry(ChoresDestination.route).savedStateHandle[ChoresDestination.editChoreIdKey] = choreId
}
