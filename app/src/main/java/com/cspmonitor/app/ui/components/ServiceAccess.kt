package com.cspmonitor.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.cspmonitor.app.CspMonitorApp
import com.cspmonitor.app.security.ServiceKey

@Stable
class ServiceAccess(private val granted: Set<ServiceKey>) {
    fun can(service: ServiceKey): Boolean = service in granted

    fun canAny(vararg services: ServiceKey): Boolean = services.any { it in granted }
}

@Composable
fun rememberServiceAccess(app: CspMonitorApp): ServiceAccess {
    val session by app.authManager.session.collectAsState()
    val grants by app.authManager.grants.collectAsState()
    return remember(session, grants) {
        ServiceAccess(app.authManager.effectiveServices(session?.username, session?.role))
    }
}
