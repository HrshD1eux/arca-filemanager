package com.Hrshd1eux.filemanager.testing

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.fail

/**
 * Ruthless automated Compose UI invariant auditor.
 * Runs programmatically on rendered Compose trees across every device size, font scale,
 * theme, locale, and RTL configuration to catch real UI/UX/accessibility defects.
 */
object UiInvariantAuditor {

    private val GARBAGE_TEXT_PATTERNS = listOf(
        Regex("""\bnull\b""", RegexOption.IGNORE_CASE),
        Regex("""\bNaN\b"""),
        Regex("""\bInfinity\b"""),
        Regex("""%\d*\$?[sdif]"""), // Unresolved printf format placeholder
        Regex("""\b1\s+(items|files|folders|entries|duplicates|apps|bytes|minutes|hours|days)\b""", RegexOption.IGNORE_CASE)
    )

    data class AuditViolation(
        val category: String,
        val message: String
    )

    data class AuditConfig(
        val checkTouchTargets: Boolean = true,
        val minTouchTargetDp: Float = 48f,
        val checkGarbageText: Boolean = true,
        val checkBoundsContainment: Boolean = true,
        val checkIconContentDescriptions: Boolean = true,
        val allowHorizontalScrollOverflow: Boolean = false
    )

    fun assertNoViolations(
        rule: ComposeContentTestRule,
        screenName: String,
        profileName: String,
        density: Density,
        config: AuditConfig = AuditConfig()
    ) {
        val violations = audit(rule, density, config)
        if (violations.isNotEmpty()) {
            val report = buildString {
                appendLine("UI INVARIANT FAILURE on [$screenName] @ [$profileName] (${violations.size} violations):")
                violations.forEachIndexed { idx, v ->
                    appendLine("  ${idx + 1}. [${v.category}] ${v.message}")
                }
            }
            fail(report)
        }
    }

    fun audit(
        rule: ComposeContentTestRule,
        density: Density,
        config: AuditConfig = AuditConfig()
    ): List<AuditViolation> {
        val violations = mutableListOf<AuditViolation>()
        val roots = rule.onAllNodes(isRoot(), useUnmergedTree = false).fetchSemanticsNodes()
        if (roots.isEmpty()) {
            violations += AuditViolation("NO_ROOTS", "Zero active semantics roots rendered.")
            return violations
        }
        val minTouchPx = with(density) { config.minTouchTargetDp.dp.toPx() }

        for (root in roots) {
            val rootBounds = root.boundsInRoot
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

                // 1. Zero-dimension interactive controls (excluding scrolled-off children inside scrollable containers)
                if ((isClickable || isToggleable) && (bounds.width <= 0f || bounds.height <= 0f)) {
                    if (!isInsideScrollable(node)) {
                        violations += AuditViolation(
                            "ZERO_SIZE",
                            "Interactive node '$label' rendered with zero size (${bounds.width}x${bounds.height}px)."
                        )
                    }
                }

                // 2. Minimum 48dp touch target using real hit-testing touchBoundsInRoot
                if (config.checkTouchTargets && (isClickable || isToggleable) && bounds.width > 0f && bounds.height > 0f) {
                    val tolerancePx = 1.5f
                    val unclippedW = node.size.width.toFloat()
                    val unclippedH = node.size.height.toFloat()
                    val inScrollable = isInsideScrollable(node)
                    val isHorizScrollEdgeClipped = inScrollable &&
                        effectiveHeight + tolerancePx >= minTouchPx &&
                        unclippedW + tolerancePx >= minTouchPx &&
                        effectiveWidth + 2f < unclippedW
                    val isVertScrollEdgeClipped = inScrollable &&
                        effectiveWidth + tolerancePx >= minTouchPx &&
                        unclippedH + tolerancePx >= minTouchPx &&
                        effectiveHeight + 2f < unclippedH
                    if (!isHorizScrollEdgeClipped && !isVertScrollEdgeClipped &&
                        (effectiveWidth + tolerancePx < minTouchPx || effectiveHeight + tolerancePx < minTouchPx)
                    ) {
                        val wDp = with(density) { effectiveWidth.toDp().value }
                        val hDp = with(density) { effectiveHeight.toDp().value }
                        violations += AuditViolation(
                            "TOUCH_TARGET",
                            "Interactive node '$label' (role=$role) touch target is ${"%.1f".format(wDp)}dp x ${"%.1f".format(hDp)}dp (< ${config.minTouchTargetDp}dp)."
                        )
                    }
                }

                // 3. Icon-only clickable controls missing accessibility label
                if (config.checkIconContentDescriptions && isClickable && texts.none { it.isNotBlank() } && desc.none { it.isNotBlank() }) {
                    if (role == Role.Button || role == Role.Image) {
                        violations += AuditViolation(
                            "A11Y_LABEL",
                            "Clickable button/icon (id=${node.id}, role=$role) at $bounds has neither text nor contentDescription."
                        )
                    }
                }

                // 4. Garbage text / unresolved placeholders / broken singular pluralization
                if (config.checkGarbageText) {
                    for (text in texts) {
                        if (text.isBlank()) continue
                        for (pattern in GARBAGE_TEXT_PATTERNS) {
                            val match = pattern.find(text)
                            if (match != null) {
                                violations += AuditViolation(
                                    "BAD_TEXT",
                                    "Suspicious rendered text '$text' matched /${pattern.pattern}/ ('${match.value}')."
                                )
                            }
                        }
                    }
                }

                // 5. Horizontal clipping / off-screen interactive control outside scrollable containers
                if (config.checkBoundsContainment && !config.allowHorizontalScrollOverflow && isClickable && bounds.width > 0f && bounds.height > 0f) {
                    if (!isInsideScrollable(node)) {
                        val tol = 2f
                        if (bounds.left < rootBounds.left - tol || bounds.right > rootBounds.right + tol) {
                            violations += AuditViolation(
                                "OFF_SCREEN_X",
                                "Clickable node '$label' overflows horizontally: $bounds vs root $rootBounds."
                            )
                        }
                    }
                }
            }

            // 6. Sibling overlap check inside non-overlapping action rows / bars
            checkSiblingButtonOverlaps(root, violations)
        }

        return violations
    }

    private fun isInsideScrollable(node: SemanticsNode): Boolean {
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

    private fun checkSiblingButtonOverlaps(
        node: SemanticsNode,
        violations: MutableList<AuditViolation>
    ) {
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
                    violations += AuditViolation(
                        "OVERLAP",
                        "Sibling clickable controls overlap by ${"%.1f".format(overlapX)}x${"%.1f".format(overlapY)}px: '$la' vs '$lb'."
                    )
                }
            }
        }
        node.children.forEach { checkSiblingButtonOverlaps(it, violations) }
    }
}
