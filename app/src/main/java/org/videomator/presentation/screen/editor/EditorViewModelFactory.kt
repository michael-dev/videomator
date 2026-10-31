package org.videomator.presentation.screen.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import org.videomator.data.di.AppModule

/**
 * Factory for creating EditorViewModel instances with project loading.
 *
 * @property projectId The ID of the project to load (null for new project)
 */
class EditorViewModelFactory(
    private val projectId: String? = null,
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(EditorViewModel::class.java)) {
            return EditorViewModel(
                initialProjectId = projectId,
                appModule = AppModule,
                projectRepository = AppModule.projectRepository,
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
