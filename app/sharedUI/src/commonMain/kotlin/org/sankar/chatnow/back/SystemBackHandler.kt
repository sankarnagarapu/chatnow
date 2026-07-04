package org.sankar.chatnow.back

import androidx.compose.runtime.Composable

/**
 * Platform-specific back-button handler registration.
 *
 * - Android: uses [androidx.activity.compose.BackHandler] to intercept
 *   the system back gesture / button.
 * - JVM / Desktop: no-op (no system back button).
 * - iOS: no-op (back is handled via SwiftUI navigation bar).
 */
@Composable
expect fun SystemBackHandler(enabled: Boolean, onBack: () -> Unit)
