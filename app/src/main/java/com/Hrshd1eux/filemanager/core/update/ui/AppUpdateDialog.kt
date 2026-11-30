package com.Hrshd1eux.filemanager.core.update.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap

import android.app.DownloadManager
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.text.style.TextOverflow
import com.Hrshd1eux.filemanager.core.designsystem.AdaptiveButtonRow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.Hrshd1eux.filemanager.R
import com.Hrshd1eux.filemanager.core.storage.apk.ApkInstaller
import com.Hrshd1eux.filemanager.core.storage.util.FileFormatter
import com.Hrshd1eux.filemanager.core.update.AppUpdateManager
import com.Hrshd1eux.filemanager.core.update.model.DownloadProgress
import com.Hrshd1eux.filemanager.core.update.model.ReleaseInfo
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File

private enum class UpdateDialogStep {
    CHECKING,
    UP_TO_DATE,
    UPDATE_AVAILABLE,
    DOWNLOADING,
    DOWNLOAD_COMPLETED,
    ERROR
}

@Composable
fun AppUpdateDialog(
    currentVersion: String,
    onDismiss: () -> Unit,
    initialRelease: ReleaseInfo? = null,
    onUserInteracted: (versionName: String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()

    var step by remember {
        mutableStateOf(
            if (initialRelease != null) {
                if (initialRelease.isUpdateAvailable) UpdateDialogStep.UPDATE_AVAILABLE else UpdateDialogStep.UP_TO_DATE
            } else {
                UpdateDialogStep.CHECKING
            }
        )
    }
    var releaseInfo by remember { mutableStateOf(initialRelease) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var downloadId by remember { mutableLongStateOf(-1L) }
    var downloadProgress by remember { mutableStateOf<DownloadProgress?>(null) }
    var downloadedApkFile by remember { mutableStateOf<File?>(null) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }

    val appIconBitmap = remember(context) {
        runCatching {
            val drawable = context.packageManager.getApplicationIcon(context.packageName)
            val sizePx = (32 * context.resources.displayMetrics.density).toInt().coerceAtLeast(64)
            drawable.toBitmap(width = sizePx, height = sizePx, config = Bitmap.Config.ARGB_8888).asImageBitmap()
        }.getOrNull()
    }

    fun runUpdateCheck() {
        step = UpdateDialogStep.CHECKING
        errorMessage = null
        downloadedApkFile = null
        scope.launch {
            AppUpdateManager.checkForUpdates(currentVersion)
                .onSuccess { release ->
                    if (release == null || !release.isUpdateAvailable) {
                        step = UpdateDialogStep.UP_TO_DATE
                        // If an older/matching downloaded APK lingered from previous runs, clean it up
                        if (release != null) {
                            AppUpdateManager.deleteDownloadedApkFile(context, release)
                        }
                    } else {
                        releaseInfo = release
                        // Only when a strictly newer update is available, check if already downloaded
                        val existingFile = AppUpdateManager.getDownloadedApkFile(context, release)
                        val isFullyDownloaded = existingFile != null &&
                            existingFile.exists() &&
                            (release.apkSize <= 0L || existingFile.length() == release.apkSize)

                        if (isFullyDownloaded) {
                            downloadedApkFile = existingFile
                            step = UpdateDialogStep.DOWNLOAD_COMPLETED
                        } else {
                            step = UpdateDialogStep.UPDATE_AVAILABLE
                        }
                    }
                }
                .onFailure { t ->
                    errorMessage = t.localizedMessage ?: "Failed to check for updates."
                    step = UpdateDialogStep.ERROR
                }
        }
    }

    LaunchedEffect(Unit) {
        if (initialRelease != null && initialRelease.isUpdateAvailable) {
            val existingFile = AppUpdateManager.getDownloadedApkFile(context, initialRelease)
            val isFullyDownloaded = existingFile != null &&
                existingFile.exists() &&
                (initialRelease.apkSize <= 0L || existingFile.length() == initialRelease.apkSize)

            if (isFullyDownloaded) {
                downloadedApkFile = existingFile
                step = UpdateDialogStep.DOWNLOAD_COMPLETED
            } else {
                step = UpdateDialogStep.UPDATE_AVAILABLE
            }
        } else if (initialRelease == null) {
            runUpdateCheck()
        }
    }

    Dialog(
        onDismissRequest = {
            if (step != UpdateDialogStep.DOWNLOADING) {
                releaseInfo?.versionName?.let(onUserInteracted)
                onDismiss()
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .widthIn(max = 500.dp)
                .padding(horizontal = 20.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                if (appIconBitmap != null) {
                    Image(
                        bitmap = appIconBitmap,
                        contentDescription = "ARCA Logo",
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(6.dp))
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                val icon = when (step) {
                    UpdateDialogStep.CHECKING -> Icons.Default.SystemUpdate
                    UpdateDialogStep.UP_TO_DATE -> Icons.Default.CheckCircle
                    UpdateDialogStep.UPDATE_AVAILABLE -> Icons.Default.NewReleases
                    UpdateDialogStep.DOWNLOADING -> Icons.Default.CloudDownload
                    UpdateDialogStep.DOWNLOAD_COMPLETED -> Icons.Default.CheckCircle
                    UpdateDialogStep.ERROR -> Icons.Default.Error
                }
                val iconTint = when (step) {
                    UpdateDialogStep.UP_TO_DATE, UpdateDialogStep.DOWNLOAD_COMPLETED -> Color(0xFF4CAF50)
                    UpdateDialogStep.UPDATE_AVAILABLE -> MaterialTheme.colorScheme.primary
                    UpdateDialogStep.ERROR -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.primary
                }

                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = when (step) {
                        UpdateDialogStep.CHECKING -> stringResource(R.string.update_checking_title)
                        UpdateDialogStep.UP_TO_DATE -> stringResource(R.string.update_up_to_date)
                        UpdateDialogStep.UPDATE_AVAILABLE -> stringResource(R.string.update_available_title)
                        UpdateDialogStep.DOWNLOADING -> stringResource(R.string.update_downloading, downloadProgress?.progressPercent ?: 0)
                        UpdateDialogStep.DOWNLOAD_COMPLETED -> stringResource(R.string.update_install_ready)
                        UpdateDialogStep.ERROR -> stringResource(R.string.update_check_failed)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Column(modifier = Modifier.fillMaxWidth()) {
                when (step) {
                    UpdateDialogStep.CHECKING -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 12.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 3.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Text(
                                text = stringResource(R.string.update_checking_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    UpdateDialogStep.UP_TO_DATE -> {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF4CAF50).copy(alpha = 0.12f),
                            border = BorderStroke(0.5.dp, Color(0xFF4CAF50).copy(alpha = 0.3f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = stringResource(R.string.update_up_to_date_desc, currentVersion),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Current version: v$currentVersion",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Release builds are directly compiled and published to the GitHub repository.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    UpdateDialogStep.UPDATE_AVAILABLE -> {
                        val release = releaseInfo
                        if (release != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = "v${release.versionName}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                if (release.apkSize > 0) {
                                    Text(
                                        text = FileFormatter.formatFileSize(release.apkSize),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = release.releaseName.ifBlank { "ARCA v${release.versionName}" },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )

                            if (release.releaseNotes.isNotBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "What's New",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 180.dp)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .padding(10.dp)
                                            .verticalScroll(rememberScrollState())
                                    ) {
                                        Text(
                                            text = release.releaseNotes,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Downloads directly in the background with automatic resume support.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    UpdateDialogStep.DOWNLOADING -> {
                        val prog = downloadProgress
                        val ratio = prog?.progressRatio ?: 0f
                        val percent = prog?.progressPercent ?: 0

                        LinearProgressIndicator(
                            progress = { ratio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            if (prog != null && prog.totalBytes > 0) {
                                Text(
                                    text = "${FileFormatter.formatFileSize(prog.bytesDownloaded)} / ${FileFormatter.formatFileSize(prog.totalBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(
                                    text = "Connecting to download server...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "$percent%",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Downloading update APK directly from GitHub Releases...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    UpdateDialogStep.DOWNLOAD_COMPLETED -> {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFF4CAF50).copy(alpha = 0.12f),
                            border = BorderStroke(0.5.dp, Color(0xFF4CAF50).copy(alpha = 0.3f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = "Update downloaded successfully!",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                val fileName = downloadedApkFile?.name ?: releaseInfo?.apkFileName ?: "ARCA-update.apk"
                                Text(
                                    text = fileName,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (!ApkInstaller.canInstallPackages(context)) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Security,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Permission required: Android requires 'Install unknown apps' permission to install the APK.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }

                    UpdateDialogStep.ERROR -> {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = "Unable to check updates",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = errorMessage ?: "Unknown network error.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }
            }
                Spacer(modifier = Modifier.height(20.dp))

                // 3. Responsive Action Buttons
                when (step) {
                    UpdateDialogStep.CHECKING -> {
                        // Progress indicator shown in body
                    }

                    UpdateDialogStep.UP_TO_DATE -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = {
                                    runCatching {
                                        uriHandler.openUri("https://github.com/HrshD1eux/arca-filemanager/releases")
                                    }
                                }
                            ) {
                                Text("Releases Webpage", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(imageVector = Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                            }
                            Button(onClick = onDismiss) {
                                Text("Close")
                            }
                        }
                    }

                    UpdateDialogStep.UPDATE_AVAILABLE -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Primary Action: Full-width Update Now (immune to vertical collapse!)
                            Button(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 46.dp),
                                onClick = {
                                    val release = releaseInfo ?: return@Button
                                    if (release.apkUrl.isBlank()) {
                                        Toast.makeText(context, "No APK asset found for this release.", Toast.LENGTH_SHORT).show()
                                        return@Button
                                    }
                                    onUserInteracted(release.versionName)
                                    step = UpdateDialogStep.DOWNLOADING
                                    errorMessage = null
                                    downloadProgress = DownloadProgress(
                                        status = DownloadManager.STATUS_RUNNING,
                                        bytesDownloaded = 0L,
                                        totalBytes = release.apkSize
                                    )
                                    downloadJob?.cancel()
                                    downloadJob = scope.launch {
                                        AppUpdateManager.downloadApkDirect(context, release).collectLatest { progress ->
                                            downloadProgress = progress
                                            if (progress.isSuccess) {
                                                val apk = AppUpdateManager.getDownloadedApkFile(context, release)
                                                downloadedApkFile = apk
                                                step = UpdateDialogStep.DOWNLOAD_COMPLETED
                                                if (apk != null && ApkInstaller.canInstallPackages(context)) {
                                                    AppUpdateManager.installUpdate(context, apk)
                                                }
                                            } else if (progress.isFailed) {
                                                errorMessage = progress.errorMessage
                                                    ?: "Download failed. Please check network and retry."
                                                step = UpdateDialogStep.ERROR
                                            }
                                        }
                                    }
                                }
                            ) {
                                Icon(imageVector = Icons.Default.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.update_now),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            // Secondary Actions: Adaptive Row that stacks on small devices
                            AdaptiveButtonRow(
                                primaryButton = {
                                    OutlinedButton(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 42.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                        onClick = {
                                            val release = releaseInfo ?: return@OutlinedButton
                                            if (release.apkUrl.isBlank()) {
                                                Toast.makeText(context, "No APK asset found for this release.", Toast.LENGTH_SHORT).show()
                                                return@OutlinedButton
                                            }
                                            runCatching {
                                                AppUpdateManager.startDownload(context, release)
                                            }.onSuccess {
                                                Toast.makeText(context, "Downloading update in background...", Toast.LENGTH_SHORT).show()
                                                onUserInteracted(release.versionName)
                                                onDismiss()
                                            }.onFailure { err ->
                                                errorMessage = err.localizedMessage ?: "Failed to start background download."
                                                step = UpdateDialogStep.ERROR
                                            }
                                        }
                                    ) {
                                        Icon(imageVector = Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(R.string.update_download_in_background),
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                secondaryButton = {
                                    TextButton(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 42.dp),
                                        onClick = {
                                            releaseInfo?.versionName?.let(onUserInteracted)
                                            onDismiss()
                                        }
                                    ) {
                                        Text(
                                            text = stringResource(R.string.update_later),
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            )
                        }
                    }

                    UpdateDialogStep.DOWNLOADING -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            OutlinedButton(
                                onClick = {
                                    downloadJob?.cancel()
                                    downloadJob = null
                                    if (downloadId != -1L) {
                                        val dm = context.getSystemService(android.content.Context.DOWNLOAD_SERVICE) as DownloadManager
                                        dm.remove(downloadId)
                                        downloadId = -1L
                                    }
                                    step = UpdateDialogStep.UPDATE_AVAILABLE
                                }
                            ) {
                                Text(stringResource(R.string.action_cancel))
                            }
                        }
                    }

                    UpdateDialogStep.DOWNLOAD_COMPLETED -> {
                        AdaptiveButtonRow(
                            primaryButton = {
                                val apk = downloadedApkFile
                                if (!ApkInstaller.canInstallPackages(context)) {
                                    Button(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 44.dp),
                                        onClick = {
                                            context.startActivity(ApkInstaller.createManageUnknownAppSourcesIntent(context))
                                        }
                                    ) {
                                        Text("Grant Permission", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                } else if (apk != null && apk.exists()) {
                                    Button(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 44.dp),
                                        onClick = {
                                            AppUpdateManager.installUpdate(context, apk)
                                                .onFailure { t ->
                                                    Toast.makeText(context, "Install failed: ${t.localizedMessage}", Toast.LENGTH_LONG).show()
                                                }
                                        }
                                    ) {
                                        Icon(imageVector = Icons.Default.SystemUpdate, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.update_install_now), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                } else {
                                    Button(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 44.dp),
                                        onClick = { runUpdateCheck() }
                                    ) {
                                        Text("Re-download", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            },
                            secondaryButton = {
                                OutlinedButton(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 44.dp),
                                    onClick = onDismiss
                                ) {
                                    Text(stringResource(R.string.action_close))
                                }
                            }
                        )
                    }

                    UpdateDialogStep.ERROR -> {
                        AdaptiveButtonRow(
                            primaryButton = {
                                Button(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 44.dp),
                                    onClick = { runUpdateCheck() }
                                ) {
                                    Text(stringResource(R.string.action_retry))
                                }
                            },
                            secondaryButton = {
                                OutlinedButton(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 44.dp),
                                    onClick = onDismiss
                                ) {
                                    Text(stringResource(R.string.action_close))
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
