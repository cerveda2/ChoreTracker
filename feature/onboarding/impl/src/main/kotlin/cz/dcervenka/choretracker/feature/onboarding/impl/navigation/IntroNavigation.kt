package cz.dcervenka.choretracker.feature.onboarding.impl.navigation

import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import cz.dcervenka.choretracker.core.design.R
import cz.dcervenka.choretracker.feature.onboarding.impl.screen.IntroScreen
import cz.dcervenka.choretracker.feature.onboarding.impl.viewmodel.IntroViewModel

fun NavGraphBuilder.introScreen() {
    composable(route = IntroDestination.route) {
        val viewModel: IntroViewModel = hiltViewModel()
        IntroScreen(onFinish = viewModel::finish)
    }
}

fun NavGraphBuilder.introReplayScreen(navController: NavHostController) {
    composable(route = IntroReplayDestination.route) {
        IntroScreen(
            onFinish = { navController.popBackStack() },
            finishLabel = stringResource(R.string.intro_done),
        )
    }
}
