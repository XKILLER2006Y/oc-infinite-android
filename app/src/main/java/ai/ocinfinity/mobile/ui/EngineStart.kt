package ai.ocinfinity.mobile.ui

import androidx.compose.runtime.Composable
import ai.ocinfinity.mobile.AppViewModel

/**
 * Starting the engine is a plain button now: the Node runtime ships inside the
 * APK, so there is no third-party app to install and no runtime permission to
 * request before the engine can boot.
 */
@Composable
fun engineStarter(vm: AppViewModel): () -> Unit = { vm.startEngine() }
