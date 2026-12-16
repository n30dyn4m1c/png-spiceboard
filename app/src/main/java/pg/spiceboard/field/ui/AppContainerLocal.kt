package pg.spiceboard.field.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import pg.spiceboard.field.AppContainer
import pg.spiceboard.field.domain.ReferenceData

val LocalAppContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer not provided") }

/**
 * Creates a ViewModel with access to the container and a SavedStateHandle. The handle holds
 * navigation arguments and the form drafts that must survive Android killing the app while
 * the camera app is open.
 */
@Composable
inline fun <reified VM : ViewModel> appViewModel(
    crossinline create: (AppContainer, SavedStateHandle) -> VM,
): VM {
    val container = LocalAppContainer.current
    return viewModel(factory = viewModelFactory { initializer { create(container, createSavedStateHandle()) } })
}

/** The Board's reference data (commodities, grade limits, ...), updated after every sync. */
@Composable
fun rememberReference(): ReferenceData {
    val container = LocalAppContainer.current
    val ref by container.reference.data.collectAsStateWithLifecycle(initialValue = ReferenceData.DEFAULT)
    return ref
}
