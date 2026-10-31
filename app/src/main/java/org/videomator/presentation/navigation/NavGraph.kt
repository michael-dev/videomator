package org.videomator.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import org.videomator.presentation.screen.editor.EditorScreen
import org.videomator.presentation.screen.editor.EditorViewModel
import org.videomator.presentation.screen.editor.EditorViewModelFactory
import org.videomator.presentation.screen.projectlist.ProjectListScreen
import org.videomator.presentation.screen.settings.SettingsScreen

/**
 * Main navigation graph for Videomator.
 *
 * This composable sets up the navigation structure for the entire application,
 * connecting all screens and handling route arguments.
 *
 * @param navController The NavHostController for navigation
 */
@Composable
fun VideomatorNavHost(
    navController: NavHostController,
) {
    NavHost(
        navController = navController,
        startDestination = NavRoutes.PROJECT_LIST,
    ) {
        // Project List Screen
        composable(NavRoutes.PROJECT_LIST) {
            ProjectListScreen(
                onProjectCreated = { projectId ->
                    // Navigate to the editor with the just-created project,
                    // so the chosen name is preserved.
                    navController.navigate(NavRoutes.editorRoute(projectId))
                },
                onProjectClick = { project ->
                    navController.navigate(NavRoutes.editorRoute(project.id))
                },
                onSettingsClick = {
                    navController.navigate(NavRoutes.SETTINGS)
                },
            )
        }

        // Editor Screen (with a project ID)
        composable(
            route = NavRoutes.EDITOR_ROUTE,
            arguments = listOf(
                navArgument(NavRoutes.ARG_PROJECT_ID) {
                    type = NavType.StringType
                    nullable = true
                },
            ),
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getString(NavRoutes.ARG_PROJECT_ID)
            EditorDestination(
                projectId = projectId,
                onBackClick = { navController.popBackStack() },
                onSettingsClick = { navController.navigate(NavRoutes.SETTINGS) },
            )
        }

        // Editor Screen (brand new project, no ID)
        composable(NavRoutes.EDITOR) {
            EditorDestination(
                projectId = null,
                onBackClick = { navController.popBackStack() },
                onSettingsClick = { navController.navigate(NavRoutes.SETTINGS) },
            )
        }

        // Settings Screen
        composable(NavRoutes.SETTINGS) {
            SettingsScreen(
                onBackClick = {
                    navController.popBackStack()
                },
            )
        }
    }
}

/**
 * Shared editor destination: creates the ViewModel via the factory
 * (keyed by project ID so each project gets its own ViewModel) and
 * shows the EditorScreen.
 */
@Composable
private fun EditorDestination(
    projectId: String?,
    onBackClick: () -> Unit,
    onSettingsClick: () -> Unit,
) {
    val factory = remember(projectId) { EditorViewModelFactory(projectId) }
    val viewModel: EditorViewModel = viewModel(
        key = projectId ?: "new_project",
        factory = factory,
    )
    EditorScreen(
        viewModel = viewModel,
        onBackClick = onBackClick,
        onSettingsClick = onSettingsClick,
    )
}
