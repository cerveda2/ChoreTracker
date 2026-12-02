package cz.dcervenka.choretracker.feature.onboarding.impl.navigation

import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import cz.dcervenka.choretracker.feature.onboarding.impl.screen.IntroScreen
import cz.dcervenka.choretracker.feature.onboarding.impl.viewmodel.IntroViewModel

fun NavGraphBuilder.introScreen() {
    composable(route = IntroDestination.route) {
        val viewModel: IntroViewModel = hiltViewModel()
        IntroScreen(onFinish = viewModel::finish)
    }
}
