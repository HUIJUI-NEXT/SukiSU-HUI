package com.hui.agent

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.ui.graphics.luminance
import androidx.core.view.WindowCompat
import com.hui.agent.ui.navigation.HuiNavigationBar
import com.hui.agent.ui.navigation.HuiNavigationRail
import com.hui.agent.ui.navigation.topLevelRoutes
import com.hui.agent.ui.theme.HuiMotion
import com.hui.agent.ui.theme.LocalReduceMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.hui.agent.ui.navigation.HuiSharedLayout
import com.hui.agent.ui.navigation.huiTitleElement
import com.hui.agent.ui.screens.*
import com.hui.agent.ui.state.OpenSessionBus
import com.hui.agent.ui.state.AppVisibility
import com.hui.agent.ui.theme.HuiTheme
import com.hui.agent.ui.viewmodel.HuiViewModelFactory
import com.hui.agent.ui.viewmodel.SettingsViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class HuiApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        AppVisibility.onResume()
    }

    override fun onPause() {
        AppVisibility.onPause()
        super.onPause()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as HuiApp).container
        setContent {
            val factory = remember { HuiViewModelFactory(container) }
            val settingsVm: SettingsViewModel = viewModel(factory = factory)
            val settings by settingsVm.state.collectAsStateWithLifecycle()
            HuiTheme(
                mode = settings.themeMode,
                wallpaperPath = settings.wallpaperPath,
                wallpaperIsVideo = settings.wallpaperIsVideo,
                wallpaperBlur = settings.wallpaperBlur,
                wallpaperAlpha = settings.wallpaperAlpha,
                wallpaperDim = settings.wallpaperDim,
                reduceMotion = settings.reduceMotion,
            ) {
                val lightSurface = MaterialTheme.colorScheme.surface.luminance() > .5f
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = lightSurface
                        isAppearanceLightNavigationBars = lightSurface
                    }
                }
                // 直接进入本机工作台。系统选择器只授权选中的文件，额外权限由用户在权限管理中申请。
                HuiNav(container, factory, settingsVm, this)
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalLayoutApi::class)
@Composable
fun HuiNav(
    container: AppContainer,
    factory: HuiViewModelFactory,
    settingsVm: SettingsViewModel,
    activity: ComponentActivity,
    embedded: Boolean = false,
    managerBridge: HuiManagerBridge? = null,
) {
    val nav = rememberNavController()
    val active by container.workspaceManager.active.collectAsStateWithLifecycle()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: "dashboard"
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val keyboard = WindowInsets.isImeVisible
    val useRail = !embedded && LocalConfiguration.current.screenWidthDp >= 680 && route in topLevelRoutes
    val reduced = LocalReduceMotion.current
    var openingProject by remember { mutableStateOf(false) }

    // 「更多」下的三个顶层标签：从更多页进入时要保留「更多」在返回栈里（返回 → 更多，而不是直接掉回项目页）
    val moreSubTabs = setOf("media", "models", "settings")
    fun switchTab(target: String) {
        val current = nav.currentDestination?.route ?: return
        if (current == target || openingProject) return
        if (target == "dashboard") {
            nav.popBackStack("dashboard", inclusive = false, saveState = true)
            return
        }
        val fromMoreGroup = current == "more" || current in moreSubTabs
        if (target == "more" || target in moreSubTabs) {
            // 更多组页面一律压栈（保留来源页作为返回落点）：
            //  from more → media/models/settings：栈 = [dashboard, more, target]，返回 → 更多
            //  同组切换：目标已在栈里就先弹回它，避免重复堆积
            if (fromMoreGroup && nav.popBackStack(target, inclusive = false)) return
            nav.navigate(target) { launchSingleTop = true }
            return
        }
        nav.navigate(target) {
            popUpTo("dashboard") { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun open(id: String, sessionId: String? = null) {
        if (openingProject || nav.currentDestination?.route != "dashboard") return
        openingProject = true
        scope.launch {
            try {
                val p = withContext(Dispatchers.IO) { container.workspaceManager.switchProject(id) }
                openingProject = false
                if (p == null) snackbar.showSnackbar("项目已不在列表中，请刷新")
                else if (nav.currentDestination?.route == "dashboard") {
                    if (sessionId != null) OpenSessionBus.request(p.id, sessionId)
                    switchTab("chat")
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) {
                openingProject = false
                snackbar.showSnackbar("打开项目失败，请检查本机存储。")
            }
        }
    }

    HuiSharedLayout { shared ->
        Scaffold(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            snackbarHost = { SnackbarHost(snackbar) },
            bottomBar = {
                if (!embedded && !keyboard && !useRail) {
                    HuiNavigationBar(current = route, onSelect = ::switchTab)
                }
            },
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(), horizontalArrangement = Arrangement.Center) {
                if (useRail) HuiNavigationRail(route, ::switchTab)
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                NavHost(
                    navController = nav, startDestination = "dashboard",
                    modifier = Modifier.widthIn(max = if (route in setOf("dashboard", "more", "editor", "terminal")) 1240.dp else 900.dp).fillMaxSize(),
                    enterTransition = {
                        if (reduced) EnterTransition.None else fadeIn(tween(HuiMotion.ExpandMs)) +
                            slideInVertically(tween(HuiMotion.ItemMoveMs, easing = HuiMotion.Standard)) { it / 25 }
                    },
                    exitTransition = { if (reduced) ExitTransition.None else fadeOut(tween(HuiMotion.ItemFadeOutMs)) },
                    popEnterTransition = { if (reduced) EnterTransition.None else fadeIn(tween(HuiMotion.FadeMs)) },
                    popExitTransition = {
                        if (reduced) ExitTransition.None else fadeOut(tween(HuiMotion.FadeMs)) +
                            slideOutHorizontally(tween(HuiMotion.ExpandMs, easing = HuiMotion.Standard)) { it / 12 }
                    },
                ) {
                    composable("dashboard") {
                        // navigation-compose 2.4+：composable { } 的 receiver 是 AnimatedContentScope（实现 AnimatedVisibilityScope）
                        val vis: AnimatedVisibilityScope = this
                        ProjectDashboardScreen(
                            factory = factory,
                            onOpenProject = { open(it) },
                            onGoPermissions = { nav.navigate("permissions") },
                            onGoSettings = { switchTab("settings") },
                            onOpenEnv = { nav.navigate("env") },
                            onOpenSession = ::open,
                            onOpenModels = { switchTab("models") },
                            managerBridge = managerBridge,
                            sharedTitleModifier = { id ->
                                with(shared) { huiTitleElement(vis, id) }
                            },
                        )
                    }
                    composable("chat") {
                        val vis: AnimatedVisibilityScope = this
                        val project = active
                        val titleModifier: Modifier = if (project == null) Modifier else with(shared) { huiTitleElement(vis, project.id) }
                        AgentChatScreen(
                            container, project,
                            onOpenEditor = { nav.navigate("editor") },
                            onOpenTerminal = { switchTab("terminal") },
                            onGoPermissions = { nav.navigate("permissions") },
                            onGoModels = { switchTab("models") },
                            onOpenProjects = { switchTab("dashboard") },
                            titleModifier = titleModifier,
                        )
                    }
                    composable("editor") {
                        CodeEditorScreen(container, active, onBack = { nav.popBackStack() }, onOpenDiff = { nav.navigate("diff") })
                    }
                    composable("terminal") {
                        TerminalScreen(container, active, onOpenProjects = { switchTab("dashboard") })
                    }
                    composable("diff") {
                        DiffReviewScreen(container, active, onBack = { nav.popBackStack() }, onOpenEditor = { if (!nav.popBackStack("editor", false)) nav.navigate("editor") { launchSingleTop = true } })
                    }
                    composable("env") {
                        EnvSetupScreen(
                            container = container,
                            onBack = { nav.popBackStack() },
                            onGoPermissions = { nav.navigate("permissions") },
                            onOpenTerminal = { switchTab("terminal") },
                        )
                    }
                    composable("more") {
                        MoreScreen(
                            current = route,
                            onSelect = ::switchTab,
                            onNavigate = { r -> nav.navigate(r) },
                        )
                    }
                    composable("media") {
                        MediaStudioScreen(
                            container = container,
                            project = active,
                            onGoModels = { switchTab("models") },
                            onOpenProjects = { switchTab("dashboard") },
                        )
                    }
                    composable("models") {
                        val vm: com.hui.agent.ui.viewmodel.ModelRouterViewModel = viewModel(factory = factory)
                        ModelRouterScreen(vm, onOpenXiaoli = { nav.navigate("xiaoli") })
                    }
                    composable("xiaoli") {
                        val vm: com.hui.agent.ui.viewmodel.XiaoliViewModel = viewModel(factory = factory)
                        XiaoliScreen(vm, onBack = { nav.popBackStack() })
                    }
                    composable("orchestration") {
                        val vm: com.hui.agent.ui.viewmodel.OrchestrationViewModel = viewModel(factory = factory)
                        OrchestrationScreen(vm, onBack = { nav.popBackStack() })
                    }
                    composable("permissions") {
                        val vm: com.hui.agent.ui.viewmodel.PermissionViewModel = viewModel(factory = factory)
                        PermissionSetupScreen(vm, activity, onBack = { nav.popBackStack() })
                    }
                    composable("audit") {
                        val vm: com.hui.agent.ui.viewmodel.AuditViewModel = viewModel(factory = factory)
                        AuditLogScreen(vm, onBack = { nav.popBackStack() }, onGoPermissions = { nav.navigate("permissions") })
                    }
                    composable("appperms") {
                        val vm: com.hui.agent.ui.viewmodel.AppPermissionsViewModel = viewModel(factory = factory)
                        AppPermissionsScreen(vm, onBack = { nav.popBackStack() }, onGoPermissionSetup = { nav.navigate("permissions") })
                    }
                    composable("about") {
                        AboutScreen(onBack = { nav.popBackStack() })
                    }
                    composable("hindsight") {
                        val vm: com.hui.agent.ui.viewmodel.HindsightViewModel = viewModel(factory = factory)
                        HindsightScreen(vm, active, onBack = { nav.popBackStack() })
                    }
                    composable("settings") {
                        SettingsScreen(settingsVm, onGoPermissions = { nav.navigate("permissions") }, onGoAudit = { nav.navigate("audit") }, onGoModels = { switchTab("models") }, onGoEnv = { nav.navigate("env") }, onGoXiaoli = { nav.navigate("xiaoli") }, onGoOrchestration = { nav.navigate("orchestration") }, onGoHindsight = { nav.navigate("hindsight") }, onGoAbout = { nav.navigate("about") }, onGoAppPerms = { nav.navigate("appperms") })
                    }
                }
                }
            }
        }
    }
}
