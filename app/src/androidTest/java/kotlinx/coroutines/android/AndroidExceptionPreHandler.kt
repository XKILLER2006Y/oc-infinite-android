package kotlinx.coroutines.android

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlin.coroutines.CoroutineContext

/**
 * Test-only stand-in for the handler that ships in `kotlinx-coroutines-android`.
 *
 * `kotlinx-coroutines-test` refuses to start a test scope unless a handler with
 * this exact class name is discoverable through a ServiceLoader. On API 36+ the
 * instrumentation classloader resolves coroutines from the test APK, while the
 * real handler class is packaged only in the app APK, so Compose's `runTest`
 * fails before the first assertion. Declaring the class in the test APK and
 * listing it in `src/androidTest/resources/META-INF/services` makes the loader
 * self-sufficient; production keeps using the real implementation.
 */
class AndroidExceptionPreHandler : CoroutineExceptionHandler {
    override val key: CoroutineContext.Key<*> get() = CoroutineExceptionHandler

    override fun handleException(context: CoroutineContext, exception: Throwable) = Unit
}
