package org.videomator.presentation.navigation

/**
 * Navigation routes for Videomator.
 * 
 * This file defines all navigation routes used in the application.
 * Routes are organized by feature/section.
 */
object NavRoutes {
    
    // Main navigation routes
    const val ROOT = "root"
    const val MAIN = "main"
    const val PROJECT_LIST = "project_list"
    const val EDITOR = "editor"
    const val SETTINGS = "settings"
    
    // Editor sub-routes (if needed for nested navigation)
    const val EDITOR_ROUTE = "editor/{projectId}"
    
    // Arguments
    const val ARG_PROJECT_ID = "projectId"
    const val ARG_PROJECT_PATH = "projectPath"
    
    /**
     * Builds the editor route with a project ID.
     */
    fun editorRoute(projectId: String?): String {
        return if (projectId != null) "editor/$projectId" else "editor"
    }
    
    /**
     * Extracts the project ID from the editor route.
     */
    fun extractProjectId(route: String): String? {
        val parts = route.split("/")
        return if (parts.size > 1 && parts[0] == "editor") parts[1] else null
    }
}
