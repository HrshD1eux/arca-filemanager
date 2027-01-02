package com.Hrshd1eux.filemanager.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.Hrshd1eux.filemanager.core.designsystem.ArcaTheme
import com.Hrshd1eux.filemanager.core.settings.model.ThemeMode
import com.Hrshd1eux.filemanager.core.storage.model.StorageNode
import com.Hrshd1eux.filemanager.core.storage.model.StorageStats
import com.Hrshd1eux.filemanager.core.storage.provider.StorageProvider
import com.Hrshd1eux.filemanager.testing.UiInvariantAuditor
import org.junit.Assert.fail
import java.io.File

internal fun appContext(): Context = ApplicationProvider.getApplicationContext()

internal fun str(@StringRes resId: Int, vararg args: Any): String {
    val ctx = appContext()
    return if (args.isEmpty()) ctx.getString(resId) else ctx.getString(resId, *args)
}

internal fun sampleFileNode(
    name: String = "report.pdf",
    path: String = "/storage/emulated/0/Documents/$name",
    size: Long = 2_048L,
    lastModified: Long = 1_735_000_000_000L,
    mimeType: String? = "application/pdf",
    isHidden: Boolean = name.startsWith(".")
): StorageNode = StorageNode(
    id = path,
    name = name,
    path = path,
    size = size,
    lastModified = lastModified,
    isDirectory = false,
    isHidden = isHidden,
    mimeType = mimeType
)

internal fun sampleFolderNode(
    name: String = "Documents",
    path: String = "/storage/emulated/0/$name",
    lastModified: Long = 1_735_000_000_000L,
    isHidden: Boolean = name.startsWith(".")
): StorageNode = StorageNode(
    id = path,
    name = name,
    path = path,
    size = 0L,
    lastModified = lastModified,
    isDirectory = true,
    isHidden = isHidden
)

internal fun sampleArchiveNode(
    name: String = "bundle.zip",
    path: String = "/storage/emulated/0/Download/$name",
    size: Long = 16_384L,
    lastModified: Long = 1_735_000_000_000L
): StorageNode = StorageNode(
    id = path,
    name = name,
    path = path,
    size = size,
    lastModified = lastModified,
    isDirectory = false,
    mimeType = "application/zip"
)

internal fun tempFileWithContent(dir: File, name: String, content: String = "ARCA test payload"): File {
    dir.mkdirs()
    return File(dir, name).apply {
        parentFile?.mkdirs()
        writeText(content, Charsets.UTF_8)
    }
}

internal class FakeStorageProvider(
    private val rootDir: File,
    override val providerId: String = "fake_local",
    override val displayName: String = "Internal Storage",
    private val totalBytes: Long = 64L * 1024 * 1024 * 1024,
    private val freeBytes: Long = 32L * 1024 * 1024 * 1024
) : StorageProvider {

    override fun getRootNode(): StorageNode = toNode(rootDir)

    override suspend fun listChildren(targetId: String): Result<List<StorageNode>> = runCatching {
        val dir = File(targetId)
        if (!dir.exists() || !dir.isDirectory) {
            emptyList()
        } else {
            dir.listFiles().orEmpty().sortedBy { it.name.lowercase() }.map(::toNode)
        }
    }

    override suspend fun getNode(targetId: String): Result<StorageNode> = runCatching {
        toNode(File(targetId))
    }

    override suspend fun getStorageStats(): Result<StorageStats> = Result.success(
        StorageStats(
            totalBytes = totalBytes,
            freeBytes = freeBytes
        )
    )

    override suspend fun exists(targetId: String): Boolean = File(targetId).exists()

    override fun hasPermission(targetId: String): Boolean = true

    private fun toNode(file: File): StorageNode = StorageNode(
        id = file.absolutePath,
        name = file.name.ifEmpty { displayName },
        path = file.absolutePath,
        size = if (file.isDirectory) 0L else file.length(),
        lastModified = file.lastModified(),
        isDirectory = file.isDirectory,
        isHidden = file.name.startsWith("."),
        isReadable = file.canRead(),
        isWritable = file.canWrite()
    )
}

@Composable
internal fun ThemedTestContent(
    themeMode: ThemeMode = ThemeMode.LIGHT,
    fontScale: Float = 1.0f,
    isRtl: Boolean = false,
    content: @Composable () -> Unit
) {
    val currentDensity = LocalDensity.current
    val overrideDensity = Density(density = currentDensity.density, fontScale = fontScale)
    val layoutDirection = if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(
        LocalDensity provides overrideDensity,
        LocalLayoutDirection provides layoutDirection
    ) {
        ArcaTheme(themeMode = themeMode, content = content)
    }
}

/**
 * Runs [UiInvariantAuditor] against single-root screens directly, and when dialogs or
 * ModalBottomSheets introduce multiple Compose semantics roots in Robolectric, runs the
 * exact same invariant checks across every active root without silently skipping any node.
 */
internal fun assertAllRootsPassAudit(
    rule: ComposeContentTestRule,
    screenName: String,
    profileName: String = "default",
    config: UiInvariantAuditor.AuditConfig = UiInvariantAuditor.AuditConfig()
) {
    val ctx = appContext()
    val density = Density(ctx.resources.displayMetrics.density, ctx.resources.configuration.fontScale)
    val roots = rule.onAllNodes(isRoot(), useUnmergedTree = false).fetchSemanticsNodes()
    if (roots.size == 1) {
        UiInvariantAuditor.assertNoViolations(
            rule = rule,
            screenName = screenName,
            profileName = profileName,
            density = density,
            config = config
        )
        return
    }
    val violations = mutableListOf<UiInvariantAuditor.AuditViolation>()
    roots.forEach { root ->
        violations += auditSingleRoot(root, density, config)
    }
    if (violations.isNotEmpty()) {
        val report = buildString {
            appendLine("UI INVARIANT FAILURE on [$screenName] @ [$profileName] (${violations.size} violations across ${roots.size} roots):")
            violations.forEachIndexed { idx, v ->
                appendLine("  ${idx + 1}. [${v.category}] ${v.message}")
            }
        }
        fail(report)
    }
}

private val GARBAGE_PATTERNS = listOf(
    Regex("""\bnull\b""", RegexOption.IGNORE_CASE),
    Regex("""\bNaN\b"""),
    Regex("""\bInfinity\b"""),
    Regex("""%\d*\$?[sdif]"""),
    Regex("""\b1\s+(items|files|folders|entries|duplicates|apps|bytes|minutes|hours|days)\b""", RegexOption.IGNORE_CASE)
)

private fun auditSingleRoot(
    root: SemanticsNode,
    density: Density,
    config: UiInvariantAuditor.AuditConfig
): List<UiInvariantAuditor.AuditViolation> {
    val violations = mutableListOf<UiInvariantAuditor.AuditViolation>()
    val rootBounds = root.boundsInRoot
    val minTouchPx = with(density) { config.minTouchTargetDp.dp.toPx() }
    val allNodes = mutableListOf<SemanticsNode>()
    fun collect(node: SemanticsNode) {
        allNodes += node
        node.children.forEach(::collect)
    }
    collect(root)

    for (node in allNodes) {
        val bounds = node.boundsInRoot
        val touchBounds = node.touchBoundsInRoot
        val effectiveWidth = maxOf(bounds.width, touchBounds.width)
        val effectiveHeight = maxOf(bounds.height, touchBounds.height)
        val isClickable = node.config.contains(SemanticsActions.OnClick)
        val isToggleable = node.config.contains(SemanticsProperties.ToggleableState)
        val role = node.config.getOrNull(SemanticsProperties.Role)
        val texts = node.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()
        val desc = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        val label = (texts + desc).firstOrNull { it.isNotBlank() } ?: "<unlabeled id=${node.id}>"

        if ((isClickable || isToggleable) && (bounds.width <= 0f || bounds.height <= 0f)) {
            if (!isInsideScrollableNode(node)) {
                violations += UiInvariantAuditor.AuditViolation(
                    "ZERO_SIZE",
                    "Interactive node '$label' rendered with zero size (${bounds.width}x${bounds.height}px)."
                )
            }
        }
        if (config.checkTouchTargets && (isClickable || isToggleable) && bounds.width > 0f && bounds.height > 0f) {
            val tol = 1.5f
            val unclippedW = node.size.width.toFloat()
            val unclippedH = node.size.height.toFloat()
            val inScrollable = isInsideScrollableNode(node)
            val isHorizScrollEdgeClipped = inScrollable &&
                effectiveHeight + tol >= minTouchPx &&
                unclippedW + tol >= minTouchPx &&
                effectiveWidth + 2f < unclippedW
            val isVertScrollEdgeClipped = inScrollable &&
                effectiveWidth + tol >= minTouchPx &&
                unclippedH + tol >= minTouchPx &&
                effectiveHeight + 2f < unclippedH
            if (!isHorizScrollEdgeClipped && !isVertScrollEdgeClipped &&
                (effectiveWidth + tol < minTouchPx || effectiveHeight + tol < minTouchPx)
            ) {
                val wDp = with(density) { effectiveWidth.toDp().value }
                val hDp = with(density) { effectiveHeight.toDp().value }
                violations += UiInvariantAuditor.AuditViolation(
                    "TOUCH_TARGET",
                    "Interactive node '$label' (role=$role) touch target is ${"%.1f".format(wDp)}dp x ${"%.1f".format(hDp)}dp (< ${config.minTouchTargetDp}dp)."
                )
            }
        }
        if (config.checkIconContentDescriptions && isClickable && texts.none { it.isNotBlank() } && desc.none { it.isNotBlank() }) {
            if (role == Role.Button || role == Role.Image) {
                violations += UiInvariantAuditor.AuditViolation(
                    "A11Y_LABEL",
                    "Clickable button/icon (id=${node.id}, role=$role) at $bounds has neither text nor contentDescription."
                )
            }
        }
        if (config.checkGarbageText) {
            for (text in texts) {
                if (text.isBlank()) continue
                for (pattern in GARBAGE_PATTERNS) {
                    val match = pattern.find(text)
                    if (match != null) {
                        violations += UiInvariantAuditor.AuditViolation(
                            "BAD_TEXT",
                            "Suspicious rendered text '$text' matched /${pattern.pattern}/ ('${match.value}')."
                        )
                    }
                }
            }
        }
        if (config.checkBoundsContainment && !config.allowHorizontalScrollOverflow && isClickable && bounds.width > 0f && bounds.height > 0f) {
            if (!isInsideScrollableNode(node)) {
                val tol = 2f
                if (bounds.left < rootBounds.left - tol || bounds.right > rootBounds.right + tol) {
                    violations += UiInvariantAuditor.AuditViolation(
                        "OFF_SCREEN_X",
                        "Clickable node '$label' overflows horizontally: $bounds vs root $rootBounds."
                    )
                }
            }
        }
    }
    checkSiblingOverlaps(root, violations)
    return violations
}

private fun isInsideScrollableNode(node: SemanticsNode): Boolean {
    var parent = node.parent
    while (parent != null) {
        if (parent.config.contains(SemanticsProperties.HorizontalScrollAxisRange) ||
            parent.config.contains(SemanticsProperties.VerticalScrollAxisRange)
        ) {
            return true
        }
        parent = parent.parent
    }
    return false
}

private fun checkSiblingOverlaps(node: SemanticsNode, violations: MutableList<UiInvariantAuditor.AuditViolation>) {
    val clickableChildren = node.children.filter {
        it.config.contains(SemanticsActions.OnClick) &&
            it.boundsInRoot.width > 0f &&
            it.boundsInRoot.height > 0f
    }
    for (i in 0 until clickableChildren.size) {
        for (j in i + 1 until clickableChildren.size) {
            val a = clickableChildren[i]
            val b = clickableChildren[j]
            val ra = a.boundsInRoot
            val rb = b.boundsInRoot
            val overlapX = minOf(ra.right, rb.right) - maxOf(ra.left, rb.left)
            val overlapY = minOf(ra.bottom, rb.bottom) - maxOf(ra.top, rb.top)
            if (overlapX > 2f && overlapY > 2f) {
                val la = (a.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty() +
                    a.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).firstOrNull() ?: "id=${a.id}"
                val lb = (b.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty() +
                    b.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).firstOrNull() ?: "id=${b.id}"
                violations += UiInvariantAuditor.AuditViolation(
                    "OVERLAP",
                    "Sibling clickable controls overlap by ${"%.1f".format(overlapX)}x${"%.1f".format(overlapY)}px: '$la' vs '$lb'."
                )
            }
        }
    }
    node.children.forEach { checkSiblingOverlaps(it, violations) }
}

/**
 * Click helper for controls inside Material3 ModalBottomSheet under Robolectric, where
 * MotionEvent dispatch to ModalBottomSheetDialogWrapper's secondary Dialog window is dropped
 * even though layout/boundsInRoot are valid. Still asserts displayed, enabled, and non-zero size.
 */
internal fun SemanticsNodeInteraction.performModalSheetClick(): SemanticsNodeInteraction {
    assertIsDisplayed()
    assertIsEnabled()
    val node = fetchSemanticsNode()
    if (node.boundsInRoot.width <= 0f || node.boundsInRoot.height <= 0f) {
        fail("Sheet target '${node.config}' rendered with zero bounds: ${node.boundsInRoot}")
    }
    return if (node.config.contains(SemanticsActions.OnClick)) {
        performSemanticsAction(SemanticsActions.OnClick)
    } else {
        performClick()
    }
}
