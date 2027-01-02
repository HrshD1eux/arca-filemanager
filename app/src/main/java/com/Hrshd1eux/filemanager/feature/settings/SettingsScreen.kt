package com.Hrshd1eux.filemanager.feature.settings

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.WifiTethering
import com.Hrshd1eux.filemanager.BuildConfig
import com.Hrshd1eux.filemanager.core.designsystem.ArcaSwitchDefaults
import com.Hrshd1eux.filemanager.core.drop.model.DropHistoryRetention
import com.Hrshd1eux.filemanager.core.update.ui.AppUpdateDialog
import com.Hrshd1eux.filemanager.core.version.rememberAppVersionInfo
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.Hrshd1eux.filemanager.R
import com.Hrshd1eux.filemanager.core.lock.manager.AppLockManager
import com.Hrshd1eux.filemanager.core.lock.model.AppLockMode
import com.Hrshd1eux.filemanager.core.settings.locale.AppLocaleManager
import com.Hrshd1eux.filemanager.core.settings.locale.findActivity
import com.Hrshd1eux.filemanager.core.settings.model.ThemeMode
import com.Hrshd1eux.filemanager.core.storage.permission.StoragePermissionManager
import com.Hrshd1eux.filemanager.feature.lock.ui.AppLockSettingsDialog
import com.Hrshd1eux.filemanager.feature.settings.components.ArchiveSettingsDialog
import com.Hrshd1eux.filemanager.feature.settings.components.LanguageSelectionDialog
import com.Hrshd1eux.filemanager.feature.settings.components.ThemeSelectionDialog
import com.Hrshd1eux.filemanager.feature.vault.components.VaultLockSettingsDialog

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onNavigateBack: () -> Unit,
    onNavigateToPrivacy: () -> Unit,
    modifier: Modifier = Modifier,
    onNavigateToAbout: () -> Unit = {},
    onNavigateToSecurityCenter: () -> Unit = {},
    onNavigateToBackup: () -> Unit = {},
    viewModel: SettingsViewModel = viewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val dynamicColor by viewModel.dynamicColor.collectAsStateWithLifecycle()
    val showHiddenFiles by viewModel.showHiddenFiles.collectAsStateWithLifecycle()
    val confirmDelete by viewModel.confirmDelete.collectAsStateWithLifecycle()
    val hapticFeedback by viewModel.hapticFeedback.collectAsStateWithLifecycle()
    val soundFeedback by viewModel.soundFeedback.collectAsStateWithLifecycle()
    val appLanguage by viewModel.appLanguage.collectAsStateWithLifecycle()
    val currentLanguageTag = remember(appLanguage) { AppLocaleManager.getCurrentLanguageTag(context) }
    val enabledArchiveFormats by viewModel.enabledArchiveFormats.collectAsStateWithLifecycle()
    val defaultArchiveFormat by viewModel.defaultArchiveFormat.collectAsStateWithLifecycle()
    val defaultCompressionLevel by viewModel.defaultCompressionLevel.collectAsStateWithLifecycle()
    val vaultLockSettings by viewModel.vaultLockSettings.collectAsStateWithLifecycle()
    val hasAllFilesAccess by viewModel.hasAllFilesAccess.collectAsStateWithLifecycle()
    val hasUsageAccess by viewModel.hasUsageAccess.collectAsStateWithLifecycle()
    val arcaDropRetention by viewModel.arcaDropRetention.collectAsStateWithLifecycle()

    DisposableEffect(lifecycleOwner) {
        viewModel.refreshPermissions(context)
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var showThemeDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showArchiveDialog by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    val versionInfo = rememberAppVersionInfo()

    var showAppLockDialog by remember { mutableStateOf(false) }
    var showUsageAccessDialog by remember { mutableStateOf(false) }
    var showArcaDropHistoryDialog by remember { mutableStateOf(false) }

    val appLockManager = remember { AppLockManager.getInstance(context) }
    val appLockSettings by appLockManager.settings.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.userMessage.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(id = R.string.settings_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Spacer(modifier = Modifier.height(2.dp))
                SettingsCategoryHeader(title = stringResource(R.string.settings_category_appearance))
            }

            item {
                SettingsCard {
                    val themeName = when (themeMode) {
                        ThemeMode.SYSTEM -> stringResource(R.string.theme_mode_system)
                        ThemeMode.LIGHT -> stringResource(R.string.theme_mode_light)
                        ThemeMode.DARK -> stringResource(R.string.theme_mode_dark)
                        ThemeMode.DYNAMIC -> stringResource(R.string.theme_mode_dynamic)
                    }
                    val themeDynamicSuffix = stringResource(R.string.settings_theme_dynamic_suffix)
                    val themeSubtitle = buildString {
                        append(themeName)
                        if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            append(themeDynamicSuffix)
                        }
                    }
                    SettingsRow(
                        title = stringResource(R.string.settings_theme),
                        subtitle = themeSubtitle,
                        icon = Icons.Default.Palette,
                        onClick = { showThemeDialog = true }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsRow(
                        title = stringResource(id = R.string.settings_language),
                        subtitle = if (currentLanguageTag.isEmpty()) {
                            stringResource(R.string.language_system_default)
                        } else {
                            AppLocaleManager.getDisplayNameForTag(currentLanguageTag)
                        },
                        icon = Icons.Default.Language,
                        onClick = { showLanguageDialog = true }
                    )
                }
            }

            item {
                SettingsCategoryHeader(title = stringResource(R.string.settings_category_file_management))
            }

            item {
                SettingsCard {
                    SettingsToggleRow(
                        title = stringResource(R.string.settings_show_hidden),
                        subtitle = stringResource(R.string.settings_show_hidden_desc),
                        icon = Icons.Default.Visibility,
                        checked = showHiddenFiles,
                        onCheckedChange = { viewModel.setShowHiddenFiles(it) }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsToggleRow(
                        title = stringResource(R.string.settings_confirm_delete),
                        subtitle = stringResource(R.string.settings_confirm_delete_desc),
                        icon = Icons.Default.DeleteOutline,
                        checked = confirmDelete,
                        onCheckedChange = { viewModel.setConfirmDelete(it) }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsToggleRow(
                        title = stringResource(R.string.settings_haptic_feedback),
                        subtitle = stringResource(R.string.settings_haptic_feedback_desc),
                        icon = Icons.Default.Vibration,
                        checked = hapticFeedback,
                        onCheckedChange = { viewModel.setHapticFeedback(it) }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsToggleRow(
                        title = stringResource(R.string.settings_sound_feedback),
                        subtitle = stringResource(R.string.settings_sound_feedback_desc),
                        icon = Icons.AutoMirrored.Filled.VolumeUp,
                        checked = soundFeedback,
                        onCheckedChange = { viewModel.setSoundFeedback(it) }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsRow(
                        title = stringResource(R.string.settings_all_files_access),
                        subtitle = if (hasAllFilesAccess) stringResource(R.string.settings_all_files_access_granted) else stringResource(R.string.settings_all_files_access_not_granted),
                        icon = Icons.Default.Storage,
                        onClick = {
                            runCatching {
                                context.startActivity(StoragePermissionManager.createManageAllFilesIntent(context))
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsRow(
                        title = stringResource(R.string.settings_usage_access),
                        subtitle = if (hasUsageAccess) stringResource(R.string.settings_usage_access_granted) else stringResource(R.string.settings_usage_access_optional),
                        icon = Icons.Default.QueryStats,
                        onClick = {
                            if (!hasUsageAccess) {
                                showUsageAccessDialog = true
                            } else {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                                }
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsRow(
                        title = "ARCA Drop Transfer History",
                        subtitle = "Retention: ${arcaDropRetention.displayName}",
                        icon = Icons.Default.WifiTethering,
                        onClick = { showArcaDropHistoryDialog = true }
                    )
                }
            }

            item {
                SettingsCategoryHeader(title = stringResource(R.string.settings_category_archives))
            }

            item {
                SettingsCard {
                    SettingsRow(
                        title = stringResource(R.string.backup_title),
                        subtitle = stringResource(R.string.settings_backup_desc),
                        icon = Icons.Default.Backup,
                        onClick = onNavigateToBackup
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsRow(
                        title = stringResource(R.string.settings_archives),
                        subtitle = stringResource(R.string.settings_archives_desc, defaultArchiveFormat.displayName, enabledArchiveFormats.size),
                        icon = Icons.Default.Archive,
                        onClick = { showArchiveDialog = true }
                    )

                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsRow(
                        title = stringResource(R.string.settings_security_center),
                        subtitle = stringResource(R.string.settings_security_center_desc),
                        icon = Icons.Default.Shield,
                        onClick = onNavigateToSecurityCenter
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    val lockModeName = when (appLockSettings.mode) {
                        AppLockMode.PIN -> stringResource(R.string.app_lock_mode_pin)
                        AppLockMode.BIOMETRIC_WITH_PIN -> stringResource(R.string.app_lock_mode_biometric)
                        AppLockMode.DISABLED -> stringResource(R.string.app_lock_status_disabled)
                    }
                    val lockSubtitle = if (appLockSettings.isConfigured) {
                        stringResource(R.string.settings_app_lock_active, lockModeName)
                    } else {
                        stringResource(R.string.settings_app_lock_disabled)
                    }
                    SettingsRow(
                        title = stringResource(R.string.settings_app_lock),
                        subtitle = lockSubtitle,
                        icon = Icons.Default.Fingerprint,
                        onClick = { showAppLockDialog = true }
                    )
                }
            }

            item {
                SettingsCategoryHeader(title = stringResource(R.string.settings_category_about))
            }

            item {
                SettingsCard {
                    SettingsRow(
                        title = stringResource(R.string.about_product_title),
                        subtitle = stringResource(R.string.settings_about_desc),
                        icon = Icons.Default.Info,
                        onClick = onNavigateToAbout
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsRow(
                        title = stringResource(R.string.settings_privacy),
                        subtitle = stringResource(R.string.settings_privacy_desc),
                        icon = Icons.Default.Security,
                        onClick = onNavigateToPrivacy
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    SettingsRow(
                        title = stringResource(R.string.settings_check_updates),
                        subtitle = stringResource(R.string.settings_check_updates_desc, versionInfo.displayVersion, versionInfo.displayBuild),
                        icon = Icons.Default.SystemUpdate,
                        onClick = { showUpdateDialog = true }
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(48.dp))
            }
        }
    }

    if (showThemeDialog) {
        ThemeSelectionDialog(
            currentThemeMode = themeMode,
            isDynamicColorEnabled = dynamicColor,
            onThemeModeSelected = { viewModel.setThemeMode(it) },
            onDynamicColorToggled = { viewModel.setDynamicColor(it) },
            onDismiss = { showThemeDialog = false }
        )
    }

    if (showLanguageDialog) {
        LanguageSelectionDialog(
            currentLanguageTag = currentLanguageTag,
            onLanguageSelected = { tag ->
                viewModel.setAppLanguage(context, tag)
                context.findActivity()?.recreate()
            },
            onDismiss = { showLanguageDialog = false }
        )
    }

    if (showArchiveDialog) {
        ArchiveSettingsDialog(
            enabledFormats = enabledArchiveFormats,
            defaultFormat = defaultArchiveFormat,
            defaultLevel = defaultCompressionLevel,
            onToggleFormat = { format, enabled -> viewModel.toggleArchiveFormat(format, enabled) },
            onSelectDefaultFormat = { viewModel.setDefaultArchiveFormat(it) },
            onSelectDefaultLevel = { viewModel.setDefaultCompressionLevel(it) },
            onDismiss = { showArchiveDialog = false }
        )
    }



    if (showAppLockDialog) {
        AppLockSettingsDialog(
            appLockManager = appLockManager,
            settings = appLockSettings,
            onDismiss = { showAppLockDialog = false }
        )
    }

    if (showUsageAccessDialog) {
        com.Hrshd1eux.filemanager.feature.cleaner.apps.components.UsageAccessExplanationDialog(
            onDismissRequest = { showUsageAccessDialog = false }
        )
    }

    if (showUpdateDialog) {
        AppUpdateDialog(
            currentVersion = versionInfo.versionName,
            onDismiss = { showUpdateDialog = false }
        )
    }

    if (showArcaDropHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showArcaDropHistoryDialog = false },
            title = {
                Text("ARCA Drop History Retention", fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Configure how long peer-to-peer Wi-Fi transfer logs are preserved:",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    DropHistoryRetention.values().forEach { option ->
                        val isSelected = arcaDropRetention == option
                        Surface(
                            onClick = {
                                viewModel.setArcaDropRetention(option)
                                showArcaDropHistoryDialog = false
                            },
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            border = BorderStroke(1.dp, if (isSelected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = {
                                        viewModel.setArcaDropRetention(option)
                                        showArcaDropHistoryDialog = false
                                    }
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = option.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                    Text(
                                        text = when (option) {
                                            DropHistoryRetention.ONE_MONTH -> "Automatically deletes entries older than 30 days"
                                            DropHistoryRetention.LIFETIME -> "Keeps history indefinitely until manually cleared"
                                            DropHistoryRetention.STOP -> "Disables history and clears all recorded entries"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = {
                            viewModel.clearArcaDropHistory()
                            showArcaDropHistoryDialog = false
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Clear All Transfer History Now")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showArcaDropHistoryDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun SettingsCategoryHeader(
    title: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 4.dp, bottom = 6.dp)
    )
}

@Composable
private fun SettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        border = androidx.compose.foundation.BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowForwardIos,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = ArcaSwitchDefaults.colors(),
            modifier = Modifier.heightIn(min = 48.dp)
        )
    }
}
