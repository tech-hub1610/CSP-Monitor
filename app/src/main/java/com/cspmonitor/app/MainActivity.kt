package com.cspmonitor.app

import android.net.Uri
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.cspmonitor.app.security.AuthRole
import com.cspmonitor.app.security.ServiceKey
import com.cspmonitor.app.online.UpdateState
import com.cspmonitor.app.ui.components.DribbbleFloatingNavBar
import com.cspmonitor.app.ui.components.DribbbleNavItem
import com.cspmonitor.app.ui.components.DownloadProgressHost
import com.cspmonitor.app.ui.components.DndChoicePrompt
import com.cspmonitor.app.ui.components.SignOutOverlay
import com.cspmonitor.app.ui.components.PermissionOnboarding
import com.cspmonitor.app.ui.components.UpdateDialog
import com.cspmonitor.app.ui.components.rememberServiceAccess
import com.cspmonitor.app.ui.icons.AppIcons
import com.cspmonitor.app.ui.screens.*
import com.cspmonitor.app.ui.theme.AppThemePalette
import com.cspmonitor.app.ui.theme.CspMonitorTheme
import com.cspmonitor.app.ui.viewmodel.AuditViewModel
import com.cspmonitor.app.ui.viewmodel.CspMonitorViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class MainActivity : FragmentActivity() {

    private val viewModel: CspMonitorViewModel by viewModels()
    private val auditViewModel: AuditViewModel by viewModels()
    private val app: CspMonitorApp
        get() = application as CspMonitorApp

    override fun onUserInteraction() {
        super.onUserInteraction()
        app.authManager.markActivity()
    }

    override fun onStart() {
        super.onStart()
        app.authManager.onAppForegrounded()
    }

    override fun onResume() {
        super.onResume()
        com.cspmonitor.app.notifications.NotificationHelper.ensureChannels(this)
        app.updateManager.checkForUpdates(manual = false)
    }

    override fun onStop() {
        super.onStop()
        app.authManager.onAppBackgrounded()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        setContent {
            val settings by viewModel.appSettings.collectAsState()
            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !settings.darkThemeEnabled
                    controller.isAppearanceLightNavigationBars = !settings.darkThemeEnabled
                }
            }
            CspMonitorTheme(
                darkTheme = settings.darkThemeEnabled,
                paletteId = settings.themePalette,
                displayScale = settings.displayScale
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    // Status bar strip blends with the page background
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsTopHeight(WindowInsets.statusBars)
                            .background(MaterialTheme.colorScheme.background)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .imePadding()
                    ) {
                        CspMonitorRoot(viewModel = viewModel, auditViewModel = auditViewModel)
                    }
                }
            }
        }
    }
}

@Composable
private fun CspMonitorRoot(viewModel: CspMonitorViewModel, auditViewModel: AuditViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = remember { context.applicationContext as CspMonitorApp }
    val session by app.authManager.session.collectAsState()
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val settings by viewModel.appSettings.collectAsState()
    val palette = AppThemePalette.fromId(settings.themePalette)
    val updateState by app.updateManager.state.collectAsState()
    val locked by app.authManager.locked.collectAsState()
    val scope = rememberCoroutineScope()
    var signingOut by remember { mutableStateOf(false) }

    LaunchedEffect(settings.autoLockEnabled, settings.autoLockMinutes) {
        app.authManager.configureAutoLock(settings.autoLockEnabled, settings.autoLockMinutes)
    }

    fun requestSignOut() {
        if (signingOut) return
        signingOut = true
        scope.launch {
            withTimeoutOrNull(6_000L) {
                runCatching { app.remoteSync.syncNow() }
                runCatching { app.auditSync.syncNow() }
            }
            app.authManager.logout()
            delay(900L)
            signingOut = false
        }
    }

    LaunchedEffect(Unit) {
        viewModel.rescheduleAlarms(context)
        viewModel.uiMessage.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            if (app.authManager.isSessionIdle()) {
                app.authManager.lock()
            }
        }
    }

    LaunchedEffect(session?.userId) {
        if (session != null) {
            kotlinx.coroutines.coroutineScope {
                launch { app.remoteSync.bootstrap() }
                launch { app.auditSync.syncNow() }
            }
        } else {
            app.remoteSync.resetBootstrapState()
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val baseRoute = currentRoute?.substringBefore("?")

    val restrictedRoutes = remember {
        mapOf(
            "csps" to ServiceKey.CSP_DIRECTORY,
            "add_csp" to ServiceKey.CSP_MANAGE,
            "edit_csp" to ServiceKey.CSP_MANAGE,
            "csp_profile" to ServiceKey.CSP_DIRECTORY,
            "csp_import" to ServiceKey.CSP_IMPORT,
            "reports" to ServiceKey.REPORTS,
            "quick_entry" to ServiceKey.REPORTS,
            "quick_queue" to ServiceKey.REPORTS,
            "detailed_report" to ServiceKey.REPORTS,
            "share_daily" to ServiceKey.SHARE_DAILY,
            "report_history" to ServiceKey.REPORT_HISTORY,
            "targets" to ServiceKey.TARGETS,
            "followups" to ServiceKey.FOLLOW_UPS,
            "hourly_monitoring" to ServiceKey.HOURLY_MONITORING,
            "analytics" to ServiceKey.ANALYTICS,
            "export" to ServiceKey.EXPORT,
            "whatsapp_templates" to ServiceKey.WHATSAPP_TEMPLATES,
            "notifications" to ServiceKey.NOTIFICATIONS,
            "settings" to ServiceKey.SETTINGS,
            "backup" to ServiceKey.BACKUP,
            "restore" to ServiceKey.RESTORE,
            "audit_workspace" to ServiceKey.CSP_AUDIT,
            "audit_new" to ServiceKey.CSP_AUDIT,
            "audit_start" to ServiceKey.CSP_AUDIT,
            "audit_form" to ServiceKey.CSP_AUDIT,
            "audit_preview" to ServiceKey.CSP_AUDIT,
            "audit_detail" to ServiceKey.CSP_AUDIT,
            "audit_findings" to ServiceKey.CSP_AUDIT,
            "audit_reports" to ServiceKey.CSP_AUDIT_REPORTS
        )
    }
    val access = rememberServiceAccess(app)

    fun resetTo(destination: String) {
        navController.navigate(destination) {
            popUpTo(navController.graph.id) { inclusive = true }
            launchSingleTop = true
        }
    }

    LaunchedEffect(session, access, baseRoute) {
        val route = baseRoute ?: return@LaunchedEffect
        if (session == null) {
            if (route != "splash" && route != "login") resetTo("login")
            return@LaunchedEffect
        }
        val routeKey = route.substringBefore("/")
        val allowed = when (routeKey) {
            "admin_management" -> session?.role == AuthRole.ADMIN
            else -> restrictedRoutes[routeKey]?.let { access.can(it) } ?: true
        }
        if (!allowed && !navController.popBackStack("dashboard", inclusive = false)) {
            resetTo("dashboard")
        }
    }

    val topLevelTabs = remember(access) {
        buildList {
            add(DribbbleNavItem("dashboard", "Home", AppIcons.Dashboard))
            if (access.can(ServiceKey.CSP_DIRECTORY)) {
                add(DribbbleNavItem("csps", "CSPs", AppIcons.Csps))
            }
            if (access.can(ServiceKey.REPORTS)) {
                add(DribbbleNavItem("reports", "Reports", AppIcons.Reports))
            }
            if (access.can(ServiceKey.FOLLOW_UPS)) {
                add(DribbbleNavItem("followups", "Follow", AppIcons.FollowUps))
            }
            if (access.can(ServiceKey.CSP_AUDIT)) {
                add(DribbbleNavItem("audit_workspace", "Audit", AppIcons.ShieldCheck))
            }
            add(DribbbleNavItem("more", "More", AppIcons.MoreMenu))
        }
    }

    val showBottomBar = baseRoute in topLevelTabs.map { it.route }
    val showUpdateDialog = when (val current = updateState) {
        is UpdateState.Checking -> current.manual
        is UpdateState.UpToDate -> current.manual
        is UpdateState.Failed -> current.manual
        UpdateState.Idle -> false
        else -> true
    }

    fun navigateTopTab(route: String) {
        navController.navigate(route) {
            popUpTo("dashboard") { saveState = true }
            launchSingleTop = true
            restoreState = (route != "followups")
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = if (showBottomBar) 70.dp else 12.dp)
                )
            }
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                NavHost(navController = navController, startDestination = "splash") {
                composable("splash") {
                    SplashScreen(viewModel) { destination ->
                        navController.navigate(destination) {
                            popUpTo("splash") { inclusive = true }
                        }
                    }
                }

                composable("login") {
                    LoginScreen(viewModel) {
                        resetTo("dashboard")
                    }
                }

                composable("dashboard") {
                    DashboardScreen(
                        viewModel = viewModel,
                        signedInName = session?.displayName,
                        onOpenQuickEntry = { cspId ->
                            if (cspId != null) navController.navigate("quick_entry?cspId=$cspId")
                            else navController.navigate("quick_entry")
                        },
                        onOpenQuickQueue = { navController.navigate("quick_queue") },
                        onOpenDetailedReport = { cspId ->
                            if (cspId != null) navController.navigate("detailed_report?cspId=$cspId")
                            else navController.navigate("detailed_report")
                        },
                        onOpenCspProfile = { cspId -> navController.navigate("csp_profile/$cspId") },
                        onOpenAddCsp = { navController.navigate("add_csp") },
                        onOpenFollowUpEntry = { cspId, person, role, phone, method ->
                            val q = "followups?cspId=${Uri.encode(cspId)}&person=${Uri.encode(person)}&role=${Uri.encode(role)}&phone=${Uri.encode(phone)}&method=${Uri.encode(method)}"
                            navController.navigate(q)
                        },
                        onOpenNotifications = { navController.navigate("notifications") },
                        onOpenTargets = { navController.navigate("targets") }
                    )
                }

                composable("csps") {
                    CspDirectoryScreen(
                        viewModel = viewModel,
                        onAddCsp = { navController.navigate("add_csp") },
                        onEditCsp = { cspId -> navController.navigate("edit_csp/$cspId") },
                        onViewProfile = { cspId -> navController.navigate("csp_profile/$cspId") },
                        onQuickReport = { cspId -> navController.navigate("quick_entry?cspId=$cspId") },
                        onDetailedReport = { cspId -> navController.navigate("detailed_report?cspId=$cspId") },
                        onAssignTarget = { cspId -> navController.navigate("targets?cspId=$cspId") },
                        onFollowUp = { cspId, person, role, phone, method ->
                            val q = "followups?cspId=${Uri.encode(cspId)}&person=${Uri.encode(person)}&role=${Uri.encode(role)}&phone=${Uri.encode(phone)}&method=${Uri.encode(method)}"
                            navController.navigate(q)
                        },
                        onOpenImport = { navController.navigate("csp_import") }
                    )
                }

                composable("add_csp") {
                    CspFormScreen(viewModel, editingCspId = null, onBack = { navController.popBackStack() })
                }

                composable(
                    "edit_csp/{cspId}",
                    arguments = listOf(navArgument("cspId") { type = NavType.StringType })
                ) { entry ->
                    CspFormScreen(
                        viewModel = viewModel,
                        editingCspId = entry.arguments?.getString("cspId"),
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    "csp_profile/{cspId}",
                    arguments = listOf(navArgument("cspId") { type = NavType.StringType })
                ) { entry ->
                    val cspId = entry.arguments?.getString("cspId").orEmpty()
                    CspProfileScreen(
                        viewModel = viewModel,
                        auditViewModel = auditViewModel,
                        cspId = cspId,
                        onBack = { navController.popBackStack() },
                        onEditCsp = { navController.navigate("edit_csp/$it") },
                        onQuickReport = { navController.navigate("quick_entry?cspId=$it") },
                        onDetailedReport = { navController.navigate("detailed_report?cspId=$it") },
                        onAssignTarget = { navController.navigate("targets?cspId=$it") },
                        onFollowUp = { id, person, role, phone, method ->
                            val q = "followups?cspId=${Uri.encode(id)}&person=${Uri.encode(person)}&role=${Uri.encode(role)}&phone=${Uri.encode(phone)}&method=${Uri.encode(method)}"
                            navController.navigate(q)
                        },
                        onOpenAudit = { auditId ->
                            navController.navigate("audit_detail/$auditId")
                        },
                        onStartAudit = { auditId ->
                            navController.navigate("audit_start/$auditId")
                        },
                        onOpenAuditReports = { navController.navigate("audit_reports") }
                    )
                }

                composable("csp_import") {
                    CspCsvImportScreen(viewModel) { navController.popBackStack() }
                }

                composable("reports") {
                    ReportsHubScreen(
                        viewModel = viewModel,
                        onOpenQuickEntry = { cspId ->
                            if (cspId != null) navController.navigate("quick_entry?cspId=$cspId")
                            else navController.navigate("quick_entry")
                        },
                        onOpenQuickQueue = { navController.navigate("quick_queue") },
                        onOpenDetailedReport = { cspId, rId ->
                            val route = buildString {
                                append("detailed_report?")
                                if (cspId != null) append("cspId=$cspId&")
                                if (rId != null) append("reportId=$rId")
                            }
                            navController.navigate(route)
                        },
                        onOpenReportHistory = { navController.navigate("report_history") },
                        onOpenHourlyMonitoring = { navController.navigate("hourly_monitoring") },
                        onOpenExport = { navController.navigate("export") },
                        onOpenShareDaily = { navController.navigate("share_daily") }
                    )
                }

                composable("share_daily") {
                    ShareDailyReportScreen(viewModel) { navController.popBackStack() }
                }

                composable(
                    "quick_entry?cspId={cspId}",
                    arguments = listOf(navArgument("cspId") { type = NavType.StringType; nullable = true; defaultValue = null })
                ) { entry ->
                    QuickEntryScreen(
                        viewModel = viewModel,
                        initialCspId = entry.arguments?.getString("cspId"),
                        onOpenQueue = { navController.navigate("quick_queue") },
                        onRedirectToDirectory = { navigateTopTab("csps") },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable("quick_queue") {
                    QuickEntryQueueScreen(
                        viewModel = viewModel,
                        onRedirectToDirectory = { navigateTopTab("csps") },
                        onExitQueue = { navController.popBackStack() }
                    )
                }

                composable(
                    "detailed_report?cspId={cspId}&reportId={reportId}",
                    arguments = listOf(
                        navArgument("cspId") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("reportId") { type = NavType.LongType; defaultValue = -1L }
                    )
                ) { entry ->
                    val rId = entry.arguments?.getLong("reportId")?.takeIf { it > 0L }
                    DetailedReportScreen(
                        viewModel = viewModel,
                        initialCspId = entry.arguments?.getString("cspId"),
                        editingReportId = rId,
                        onBack = { navController.popBackStack() }
                    )
                }

                composable("report_history") {
                    ReportHistoryScreen(
                        viewModel = viewModel,
                        onEditReport = { cspId, reportId ->
                            navController.navigate("detailed_report?cspId=$cspId&reportId=$reportId")
                        },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable("hourly_monitoring") {
                    HourlyMonitoringScreen(
                        viewModel = viewModel,
                        onQuickEntry = { cspId -> navController.navigate("quick_entry?cspId=$cspId") },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    "targets?cspId={cspId}",
                    arguments = listOf(navArgument("cspId") { type = NavType.StringType; nullable = true; defaultValue = null })
                ) { entry ->
                    TargetsScreen(
                        viewModel = viewModel,
                        initialCspId = entry.arguments?.getString("cspId"),
                        onBack = { navController.popBackStack() }
                    )
                }

                composable(
                    "followups?cspId={cspId}&person={person}&role={role}&phone={phone}&method={method}",
                    arguments = listOf(
                        navArgument("cspId") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("person") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("role") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("phone") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("method") { type = NavType.StringType; nullable = true; defaultValue = null }
                    )
                ) { entry ->
                    val prefillId = entry.arguments?.getString("cspId")
                    FollowUpsScreen(
                        viewModel = viewModel,
                        prefillCspId = prefillId,
                        prefillPerson = entry.arguments?.getString("person"),
                        prefillRole = entry.arguments?.getString("role"),
                        prefillPhone = entry.arguments?.getString("phone"),
                        prefillMethod = entry.arguments?.getString("method"),
                        onBack = if (prefillId != null) { { navController.popBackStack() } } else null
                    )
                }

                composable("analytics") {
                    AnalyticsScreen(
                        viewModel = viewModel,
                        onOpenCspProfile = { navController.navigate("csp_profile/$it") },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable("export") {
                    ReportsExportScreen(viewModel) { navController.popBackStack() }
                }

                composable("whatsapp_templates") {
                    WhatsAppTemplatesScreen(viewModel) { navController.popBackStack() }
                }

                composable("notifications") {
                    NotificationsScreen(viewModel) { navController.popBackStack() }
                }

                composable("settings") {
                    SettingsScreen(
                        viewModel = viewModel,
                        onOpenHourlyConfig = { navController.navigate("hourly_monitoring") },
                        onOpenWhatsAppTemplates = { navController.navigate("whatsapp_templates") },
                        onOpenBackup = { navController.navigate("backup") },
                        onOpenRestore = { navController.navigate("restore") },
                        onOpenImport = { navController.navigate("csp_import") },
                        onSignOut = { requestSignOut() },
                        onCheckForUpdates = { app.updateManager.checkForUpdates(manual = true) },
                        onBack = { navController.popBackStack() }
                    )
                }

                composable("admin_management") {
                    AdminManagementScreen(
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() },
                        onOpenParameters = { navController.navigate("settings") },
                        onOpenTargets = { navController.navigate("targets") },
                        onOpenHourly = { navController.navigate("hourly_monitoring") },
                        onOpenNotifications = { navController.navigate("notifications") }
                    )
                }

                composable("backup") {
                    BackupScreen(viewModel) { navController.popBackStack() }
                }

                composable("restore") {
                    RestoreScreen(viewModel) { navController.popBackStack() }
                }

                composable("audit_workspace") {
                    AuditWorkspaceScreen(
                        auditViewModel = auditViewModel,
                        onBack = { navController.popBackStack() },
                        onNewAudit = { navController.navigate("audit_new") },
                        onOpenAudit = { id -> navController.navigate("audit_detail/$id") },
                        onOpenReports = { navController.navigate("audit_reports") },
                        onOpenFindings = { navController.navigate("audit_findings") },
                        showReports = access.can(ServiceKey.CSP_AUDIT_REPORTS)
                    )
                }

                composable("audit_new") {
                    AuditCspSelectionScreen(
                        auditViewModel = auditViewModel,
                        onBack = { navController.popBackStack() },
                        onDraftReady = { id ->
                            navController.navigate("audit_start/$id") {
                                popUpTo("audit_new") { inclusive = true }
                            }
                        }
                    )
                }

                composable(
                    "audit_start/{auditId}",
                    arguments = listOf(navArgument("auditId") { type = NavType.LongType })
                ) { entry ->
                    val id = entry.arguments?.getLong("auditId") ?: return@composable
                    AuditStartScreen(
                        auditViewModel = auditViewModel,
                        auditId = id,
                        onBack = { navController.popBackStack() },
                        onContinue = {
                            navController.navigate("audit_form/$id") {
                                popUpTo("audit_start/{auditId}") { inclusive = true }
                            }
                        }
                    )
                }

                composable(
                    "audit_form/{auditId}?section={section}&adminEdit={adminEdit}",
                    arguments = listOf(
                        navArgument("auditId") { type = NavType.LongType },
                        navArgument("section") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("adminEdit") { type = NavType.BoolType; defaultValue = false }
                    )
                ) { entry ->
                    val id = entry.arguments?.getLong("auditId") ?: return@composable
                    AuditFormScreen(
                        auditViewModel = auditViewModel,
                        auditId = id,
                        initialSection = entry.arguments?.getString("section"),
                        adminEdit = entry.arguments?.getBoolean("adminEdit") == true,
                        onBack = { navController.popBackStack() },
                        onPreview = { navController.navigate("audit_preview/$id") }
                    )
                }

                composable(
                    "audit_preview/{auditId}",
                    arguments = listOf(navArgument("auditId") { type = NavType.LongType })
                ) { entry ->
                    val id = entry.arguments?.getLong("auditId") ?: return@composable
                    AuditPreviewScreen(
                        auditViewModel = auditViewModel,
                        auditId = id,
                        onBack = { navController.popBackStack() },
                        onEditSection = { code ->
                            navController.navigate("audit_form/$id?section=$code") {
                                popUpTo("audit_preview/{auditId}") { inclusive = true }
                            }
                        },
                        onSubmitted = { submittedId ->
                            navController.navigate("audit_detail/$submittedId") {
                                popUpTo("audit_workspace") { inclusive = false }
                            }
                        }
                    )
                }

                composable(
                    "audit_detail/{auditId}",
                    arguments = listOf(navArgument("auditId") { type = NavType.LongType })
                ) { entry ->
                    val id = entry.arguments?.getLong("auditId") ?: return@composable
                    AuditDetailScreen(
                        auditViewModel = auditViewModel,
                        auditId = id,
                        onBack = { navController.popBackStack() },
                        onContinueDraft = { draftId ->
                            navController.navigate("audit_start/$draftId")
                        },
                        onEditSubmitted = { submittedId ->
                            navController.navigate("audit_form/$submittedId?adminEdit=true")
                        },
                        onDeleted = { navController.popBackStack() }
                    )
                }

                composable("audit_reports") {
                    AuditReportsScreen(
                        auditViewModel = auditViewModel,
                        onBack = { navController.popBackStack() },
                        onOpenAudit = { id -> navController.navigate("audit_detail/$id") }
                    )
                }

                composable("audit_findings") {
                    AuditFindingsScreen(
                        auditViewModel = auditViewModel,
                        onBack = { navController.popBackStack() },
                        onOpenAudit = { id -> navController.navigate("audit_detail/$id") }
                    )
                }

                composable("more") {
                    MoreMenuScreen(
                        viewModel = viewModel,
                        onNavigate = { route ->
                            if (route == "app_updates") {
                                app.updateManager.checkForUpdates(manual = true)
                            } else {
                                navController.navigate(route)
                            }
                        },
                        onSignOut = { requestSignOut() },
                        updatesAvailable = updateState is UpdateState.Available
                    )
                }
            }
        }
        }

        // Dribbble Floating Pill Navigation Dock (Clean Minimalist)
        if (showBottomBar) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                DribbbleFloatingNavBar(
                    items = topLevelTabs,
                    currentRoute = baseRoute,
                    onSelect = { navigateTopTab(it) },
                    palette = palette
                )
            }
        }

        if (showUpdateDialog) {
            UpdateDialog(
                state = updateState,
                onUpdate = { app.updateManager.downloadAndInstall() },
                onLater = { app.updateManager.dismiss() },
                onInstall = { app.updateManager.installDownloaded() },
                onCancelDownload = { app.updateManager.cancelDownload() },
                onRetry = {
                    val failed = updateState as? UpdateState.Failed
                    if (failed?.manifest != null) {
                        app.updateManager.downloadAndInstall()
                    } else {
                        app.updateManager.checkForUpdates(manual = true)
                    }
                },
                onOpenPermission = { app.updateManager.openInstallPermissionSettings() }
            )
        }

        PermissionOnboarding(visible = true)

        val bootstrapUser by app.remoteSync.initialBootstrapUser.collectAsState()
        session?.let { active ->
            com.cspmonitor.app.ui.components.FirstLoginOnboarding(
                session = active,
                currentBcName = settings.auditBcName,
                biometricEnabled = settings.biometricEnabled,
                remoteBootstrapDone = bootstrapUser == active.userId,
                onSaveBcName = { name ->
                    viewModel.saveAdminBcNameOnce(name)
                },
                onEnableBiometric = {
                    viewModel.updateSettings { it.copy(biometricEnabled = true, autoLockEnabled = true) }
                }
            )
        }

        DndChoicePrompt(
            settings = settings,
            onChoice = { choice ->
                viewModel.updateSettings { it.copy(dndBypassChoice = choice) }
            }
        )

        DownloadProgressHost()

        val lockSession = session
        if (locked && lockSession != null && !signingOut) {
            com.cspmonitor.app.ui.components.AppLockOverlay(
                session = lockSession,
                pinConfigured = settings.pinEnabled && app.pinManager.hasPinConfigured(),
                biometricEnabled = settings.biometricEnabled,
                onUnlocked = { }
            )
        }

        AnimatedVisibility(
            visible = signingOut,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            SignOutOverlay()
        }
        BackHandler(enabled = signingOut) { }
    }
}
