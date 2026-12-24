package com.cinenova.admin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cinenova.admin.data.model.AdminConfig
import com.cinenova.admin.ui.components.PublishBar
import com.cinenova.admin.ui.components.StatusPill
import com.cinenova.admin.ui.screens.LayoutScreen
import com.cinenova.admin.ui.screens.LoginScreen
import com.cinenova.admin.ui.screens.OverviewScreen
import com.cinenova.admin.ui.screens.PostersScreen
import com.cinenova.admin.ui.screens.ToolsScreen
import com.cinenova.admin.ui.screens.UpdatesScreen
import com.cinenova.admin.ui.theme.AdminBg
import com.cinenova.admin.ui.theme.AdminBgDeep
import com.cinenova.admin.ui.theme.AdminCyan
import com.cinenova.admin.ui.theme.AdminTextMuted
import com.cinenova.admin.ui.theme.CineNovaAdminTheme
import com.cinenova.admin.ui.viewmodel.AdminTab
import com.cinenova.admin.ui.viewmodel.AdminViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CineNovaAdminTheme {
                CineNovaAdminRoot()
            }
        }
    }
}

@Composable
private fun CineNovaAdminRoot(vm: AdminViewModel = viewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()

    if (!state.isAuthenticated) {
        LoginScreen(
            isVerifying = state.isVerifying,
            error = state.loginError,
            onLogin = vm::loginWithToken
        )
        return
    }

    Scaffold(
        containerColor = AdminBg,
        topBar = {
            Surface(color = AdminBgDeep) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 36.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "CineNova",
                                fontSize = 19.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(Modifier.width(8.dp))
                            StatusPill(text = "ADMIN", ok = true)
                        }
                        Text(
                            text = "GitHub + Firebase Command Center",
                            style = MaterialTheme.typography.labelSmall,
                            color = AdminTextMuted
                        )
                    }
                    IconButton(onClick = vm::syncAll, enabled = !state.isSyncing) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Sync All",
                            tint = AdminCyan
                        )
                    }
                }
            }
        },
        bottomBar = {
            Column {
                PublishBar(
                    status = state.statusBanner,
                    isDirty = state.isDirty,
                    isError = state.statusIsError,
                    isPublishing = state.isPublishing,
                    onPublish = { vm.publishChanges() }
                )
                NavigationBar(containerColor = AdminBgDeep) {
                    AdminTab.entries.forEach { tab ->
                        val icon = when (tab) {
                            AdminTab.OVERVIEW -> Icons.Filled.Home
                            AdminTab.POSTERS -> Icons.Filled.PlayArrow
                            AdminTab.LAYOUT -> Icons.Filled.List
                            AdminTab.UPDATES -> Icons.Filled.Refresh
                            AdminTab.SYSTEM -> Icons.Filled.Build
                        }
                        NavigationBarItem(
                            selected = state.selectedTab == tab,
                            onClick = { vm.selectTab(tab) },
                            icon = { Icon(icon, contentDescription = tab.label) },
                            label = { Text(tab.label, fontSize = 10.5.sp, fontWeight = FontWeight.Bold) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AdminBg)
                .padding(innerPadding)
        ) {
            when (state.selectedTab) {
                AdminTab.OVERVIEW -> OverviewScreen(
                    state = state,
                    onOpenUpdates = { vm.selectTab(AdminTab.UPDATES) },
                    onOpenPosters = { vm.selectTab(AdminTab.POSTERS) },
                    onOpenFirebaseSetup = { vm.selectTab(AdminTab.SYSTEM) }
                )
                AdminTab.POSTERS -> PostersScreen(
                    state = state,
                    onSelectCategory = vm::loadPosterCategory,
                    onSearchQueryChange = vm::onSearchQueryChange,
                    onSearchSubmit = vm::runCatalogSearch,
                    onPushPosterNow = vm::sendPosterPushNow,
                    onPinHero = vm::pinToHero,
                    onPinShelf = vm::pinToShelf,
                    onRemoveHero = vm::removeHeroPin,
                    onRemoveShelf = vm::removeShelfPin,
                    onShelfTitleChange = { title -> vm.updateConfig { it.copy(featuredShelfTitle = title) } },
                    buildFcmPayload = vm::buildFcmPayloadJson
                )
                AdminTab.LAYOUT -> LayoutScreen(
                    state = state,
                    onMoveHomeSection = vm::moveHomeSection,
                    onToggleHomeSection = vm::toggleHomeSection,
                    onResetHomeOrder = {
                        vm.updateConfig {
                            it.copy(
                                homeLayoutOrder = AdminConfig.DEFAULT_HOME_ORDER,
                                hiddenHomeSections = emptySet()
                            )
                        }
                    },
                    onMoveCategoryTab = vm::moveCategoryTab,
                    onToggleCategoryTab = vm::toggleCategoryTab,
                    onSetAdultEnabled = vm::setAdultTabEnabled,
                    onSetAdultPinRequired = { req -> vm.updateConfig { it.copy(adultTabRequirePin = req) } },
                    onUpdateConfig = vm::updateConfig
                )
                AdminTab.UPDATES -> UpdatesScreen(
                    state = state,
                    onUpdateConfig = vm::updateConfig,
                    onDownloadAndTestApk = vm::downloadAndTestApk,
                    onRolloutRelease = vm::rolloutReleaseToAll
                )
                AdminTab.SYSTEM -> ToolsScreen(
                    state = state,
                    onUpdateConfig = vm::updateConfig,
                    onRunHealthCheck = vm::runHealthCheck,
                    onSaveFirebaseSettings = vm::saveFirebaseSettings,
                    onApplyRawJson = vm::applyRawJson,
                    buildFcmPayload = vm::buildFcmPayloadJson,
                    onSignOut = vm::signOut
                )
            }
        }
    }
}
