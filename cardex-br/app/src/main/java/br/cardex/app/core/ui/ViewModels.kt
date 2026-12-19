package br.cardex.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import br.cardex.app.AppContainer
import br.cardex.app.CarDexApplication

@Composable
fun appContainer(): AppContainer = (LocalContext.current.applicationContext as CarDexApplication).container

/** Cria ViewModels com acesso ao [AppContainer], sem framework de DI. */
@Composable
inline fun <reified VM : ViewModel> appViewModel(key: String? = null, crossinline create: (AppContainer) -> VM): VM {
    val container = appContainer()
    return viewModel(key = key, initializer = { create(container) })
}
