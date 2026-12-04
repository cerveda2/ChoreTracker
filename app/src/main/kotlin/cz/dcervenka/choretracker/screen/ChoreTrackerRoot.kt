package cz.dcervenka.choretracker.screen

import android.graphics.drawable.ColorDrawable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import cz.dcervenka.choretracker.BuildConfig
import cz.dcervenka.choretracker.core.common.performance.PerformanceTraceName
import cz.dcervenka.choretracker.core.design.ChoreTrackerTheme
import cz.dcervenka.choretracker.core.design.components.ChoreScaffold
import cz.dcervenka.choretracker.core.design.components.ExtendedFabReservedHeight
import cz.dcervenka.choretracker.core.design.components.LoadingState
import cz.dcervenka.choretracker.core.design.performance.TrackScreenLoad
import cz.dcervenka.choretracker.core.model.settings.ThemeMode
import cz.dcervenka.choretracker.core.notifications.ui.NotificationPermissionRequest
import cz.dcervenka.choretracker.core.updates.ui.InAppUpdatePrompt
import cz.dcervenka.choretracker.feature.auth.impl.navigation.authScreen
import cz.dcervenka.choretracker.feature.chores.impl.navigation.ChoresDestination
import cz.dcervenka.choretracker.feature.chores.impl.navigation.choresScreen
import cz.dcervenka.choretracker.feature.chores.impl.navigation.openChoreEditor
import cz.dcervenka.choretracker.feature.dashboard.impl.navigation.DashboardDestination
import cz.dcervenka.choretracker.feature.dashboard.impl.navigation.dashboardScreen
import cz.dcervenka.choretracker.feature.onboarding.impl.navigation.IntroReplayDestination
import cz.dcervenka.choretracker.feature.onboarding.impl.navigation.introReplayScreen
import cz.dcervenka.choretracker.feature.onboarding.impl.navigation.introScreen
import cz.dcervenka.choretracker.feature.onboarding.impl.navigation.onboardingScreen
import cz.dcervenka.choretracker.feature.settings.impl.navigation.HouseholdSettingsDestination
import cz.dcervenka.choretracker.feature.settings.impl.navigation.SettingsDestination
import cz.dcervenka.choretracker.feature.settings.impl.navigation.settingsScreen
import cz.dcervenka.choretracker.feature.stats.impl.navigation.statsScreen
import cz.dcervenka.choretracker.navigation.RootDestination
import cz.dcervenka.choretracker.navigation.topLevelDestinations
import cz.dcervenka.choretracker.viewmodel.AppViewModel

@Composable
fun ChoreTrackerRoot(
    viewModel: AppViewModel = hiltViewModel(),
) {
    val navController = rememberNavController()
    val updateSnackbarHostState = remember { SnackbarHostState() }
    val rootDestination by viewModel.rootDestination.collectAsStateWithLifecycle()
    val themeSettings by viewModel.themeSettings.collectAsStateWithLifecycle()
    var notificationPromptSettled by remember { mutableStateOf(false) }
    TrackScreenLoad(PerformanceTraceName.STARTUP_ROUTING, isLoading = rootDestination == RootDestination.Loading)
    // NavHost's startDestination must stay fixed for the life of this composition - feeding it a
    // changed value (keying this remember on rootDestination itself) makes NavHost rebuild its
    // whole graph on every Auth/Onboarding/Main transition, racing the LaunchedEffect below
    // (the actual, intended mechanism for those transitions) and crashing with "destination is
    // not a direct child of this NavGraph". Keying on "have we left Loading yet" instead - a
    // boolean that flips once and never again, since rootDestination never returns to Loading -
    // computes the value once on the first non-Loading frame and never touches it again.
    val startDestination = remember(rootDestination != RootDestination.Loading) {
        rootDestination.takeIf { it != RootDestination.Loading }?.route
    }
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val currentRoute = currentDestination?.route
    val showBottomBar = topLevelDestinations.any { destination -> currentRoute == destination.route }
    // Shared by the bottom nav bar's own tab switches and Home's avatar-to-Settings shortcut, so
    // both go through the same save/restore-state semantics rather than a plain navigate(route).
    // Dashboard rather than the graph's start destination, which a section change below pops off.
    val navigateToTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(DashboardDestination.route) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    // The most recent RootDestination this effect has already navigated for. Seeded with
    // whatever rootDestination already is on this composition's first frame (rememberSaveable
    // restores that same value across a config change), so a rotation that doesn't cross a
    // section boundary - e.g. while several screens deep in Settings - isn't mistaken for a
    // fresh Auth/Onboarding/Main transition. Comparing against navController.currentDestination
    // instead would force-navigate back to that section's start route on every rotation,
    // clobbering the NavController's own restored back stack.
    var lastHandledRootDestination by rememberSaveable { mutableStateOf(rootDestination) }

    LaunchedEffect(rootDestination) {
        if (rootDestination == RootDestination.Loading) return@LaunchedEffect
        if (rootDestination == lastHandledRootDestination) return@LaunchedEffect
        lastHandledRootDestination = rootDestination
        // Clears the whole back stack: popping only up to the start destination left the section
        // the app launched in (e.g. Auth) under the new one, so back returned to it.
        navController.navigate(rootDestination.route) {
            popUpTo(navController.graph.id) {
                inclusive = true
            }
            launchSingleTop = true
            restoreState = false
        }
    }

    val systemDarkTheme = isSystemInDarkTheme()
    val darkTheme = when (themeSettings.mode) {
        ThemeMode.SYSTEM -> systemDarkTheme
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    // ComponentActivity + enableEdgeToEdge() gives no AppCompat/setDefaultNightMode hook, so the
    // status/nav bar icon appearance and the window background (both otherwise driven by the
    // -night resource qualifier, i.e. the system setting, not this screen's ThemeMode - which can
    // disagree with it) have to be pushed explicitly whenever the effective theme changes. Keyed
    // on darkTheme (not a plain SideEffect) so it runs once per actual change, not every
    // recomposition. These colors mirror values/themes.xml and values-night/themes.xml.
    val view = LocalView.current
    LaunchedEffect(darkTheme, view) {
        val window = (view.context as? android.app.Activity)?.window ?: return@LaunchedEffect
        val insetsController = WindowCompat.getInsetsController(window, view)
        insetsController.isAppearanceLightStatusBars = !darkTheme
        insetsController.isAppearanceLightNavigationBars = !darkTheme
        val windowBackground = if (darkTheme) Color(0xFF171311) else Color(0xFFF4EEE5)
        window.setBackgroundDrawable(ColorDrawable(windowBackground.toArgb()))
    }

    ChoreTrackerTheme(darkTheme = darkTheme, useDynamicColor = themeSettings.dynamicColor) {
        ChoreScaffold(
            snackbarHostState = updateSnackbarHostState,
            snackbarHostModifier = Modifier.padding(bottom = ExtendedFabReservedHeight),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                AnimatedVisibility(
                    visible = showBottomBar && rootDestination != RootDestination.Loading,
                    enter = fadeIn(tween(300)),
                    exit = fadeOut(tween(300)),
                ) {
                    NavigationBar(tonalElevation = 0.dp) {
                        topLevelDestinations.forEach { destination ->
                            val selected = currentRoute == destination.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(destination.route) },
                                icon = { Icon(destination.icon, contentDescription = null) },
                                label = { Text(stringResource(destination.labelRes)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
                            )
                        }
                    }
                }
            },
        ) { _ ->
            if (rootDestination == RootDestination.Loading) {
                LoadingState(
                    message = stringResource(cz.dcervenka.choretracker.core.design.R.string.common_loading_app),
                    modifier = Modifier,
                )
            } else if (startDestination != null) {
                NavHost(
                    navController = navController,
                    startDestination = startDestination,
                    modifier = Modifier,
                    enterTransition = { fadeIn(tween(300)) },
                    exitTransition = { fadeOut(tween(300)) },
                    popEnterTransition = { fadeIn(tween(300)) },
                    popExitTransition = { fadeOut(tween(300)) },
                ) {
                    introScreen()
                    introReplayScreen(navController = navController)
                    authScreen()
                    onboardingScreen(navController = navController)
                    dashboardScreen(
                        navController = navController,
                        onOpenSettings = { navigateToTab(SettingsDestination.route) },
                        onOpenChores = { navigateToTab(ChoresDestination.route) },
                        onEditChore = { choreId ->
                            navigateToTab(ChoresDestination.route)
                            navController.openChoreEditor(choreId)
                        },
                        onInvite = {
                            navigateToTab(SettingsDestination.route)
                            navController.navigate(HouseholdSettingsDestination.route)
                        },
                        notificationPromptSettled = { notificationPromptSettled },
                    )
                    choresScreen()
                    statsScreen(navController = navController)
                    settingsScreen(
                        navController = navController,
                        onOpenIntro = { navController.navigate(IntroReplayDestination.route) },
                    )
                }
                if (rootDestination == RootDestination.Main) {
                    NotificationPermissionRequest(onSettled = { notificationPromptSettled = true })
                    if (!BuildConfig.DEBUG && notificationPromptSettled && showBottomBar) {
                        InAppUpdatePrompt(snackbarHostState = updateSnackbarHostState)
                    }
                }
            }
        }
    }
}
