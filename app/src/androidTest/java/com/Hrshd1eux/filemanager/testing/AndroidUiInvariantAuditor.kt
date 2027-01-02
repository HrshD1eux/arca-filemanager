package com.Hrshd1eux.filemanager.testing

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.fail

/**
 * Tier 3 on-device Compose UI invariant auditor (runs on Pixel 6 Pro and physical devices).
 * Audits ALL active semantics roots (main screen + any open dialogs/sheets/menus).
 */
object AndroidUiInvariantAuditor {

    private val BAD_TEXT_PATTERNS = listOf(
        Regex("""\bnull\b""", RegexOption.IGNORE_CASE),
        Regex("""\bNaN\b"""),
        Regex("""\bInfinity\b"""),
        Regex("""%\d*\$?[sdif]"""),
        Regex("""\b1\s+(items|files|folders|entries|duplicates|apps|bytes)\b""", RegexOption.IGNORE_CASE)
    )

    fun assertHealthyScreen(
        rule: ComposeTestRule,
        screenName: String,
        density: Density,
        checkTouchTargets: Boolean = true
    ) {
        val roots = rule.onAllNodes(isRoot(), useUnmergedTree = false).fetchSemanticsNodes()
        if (roots.isEmpty()) {
            fail("[$screenName] has zero active semantics roots.")
        }

        val minTouchPx = with(density) { 48.dp.toPx() }
        val violations = mutableListOf<String>()

        fun isInsideScrollable(node: SemanticsNode): Boolean {
            var p = node.parent
            while (p != null) {
                if (p.config.contains(SemanticsProperties.HorizontalScrollAxisRange) ||
                    p.config.contains(SemanticsProperties.VerticalScrollAxisRange)
                ) {
                    return true
                }
                p = p.parent
            }
            return false
        }

        fun walk(node: SemanticsNode) {
            val bounds = node.boundsInRoot
            val touchBounds = node.touchBoundsInRoot
            val effectiveWidth = maxOf(bounds.width, touchBounds.width)
            val effectiveHeight = maxOf(bounds.height, touchBounds.height)

            val isClickable = node.config.contains(SemanticsActions.OnClick)
            val texts = node.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()
            val desc = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
            val label = (texts + desc).firstOrNull { it.isNotBlank() } ?: "id=${node.id}"

            if (isClickable && (bounds.width <= 0f || bounds.height <= 0f)) {
                // Scrolled-off children inside a LazyRow/Row.horizontalScroll report 0x0 clipped bounds cleanly.
                if (!isInsideScrollable(node)) {
                    violations += "[ZERO_SIZE] '$label' has ${bounds.width}x${bounds.height}px"
                }
            } else if (checkTouchTargets && isClickable) {
                val unclippedW = node.size.width.toFloat()
                val unclippedH = node.size.height.toFloat()
                val inScrollable = isInsideScrollable(node)
                val isHorizScrollEdgeClipped = inScrollable &&
                    effectiveHeight + 2f >= minTouchPx &&
                    unclippedW + 2f >= minTouchPx &&
                    effectiveWidth + 2f < unclippedW
                val isVertScrollEdgeClipped = inScrollable &&
                    effectiveWidth + 2f >= minTouchPx &&
                    unclippedH + 2f >= minTouchPx &&
                    effectiveHeight + 2f < unclippedH
                if (!isHorizScrollEdgeClipped && !isVertScrollEdgeClipped &&
                    (effectiveWidth + 2f < minTouchPx || effectiveHeight + 2f < minTouchPx)
                ) {
                    val wDp = with(density) { effectiveWidth.toDp().value }
                    val hDp = with(density) { effectiveHeight.toDp().value }
                    violations += "[TOUCH_TARGET] '$label' touch target is ${"%.1f".format(wDp)}x${"%.1f".format(hDp)}dp (<48dp)"
                }
            }

            if (isClickable && texts.none { it.isNotBlank() } && desc.none { it.isNotBlank() }) {
                val role = node.config.getOrNull(SemanticsProperties.Role)
                if (role == Role.Button || role == Role.Image) {
                    violations += "[A11Y_LABEL] Clickable icon/button '$label' missing contentDescription"
                }
            }

            texts.forEach { t ->
                BAD_TEXT_PATTERNS.forEach { regex ->
                    if (regex.containsMatchIn(t)) {
                        violations += "[BAD_TEXT] '$t' matched /${regex.pattern}/"
                    }
                }
            }
            node.children.forEach(::walk)
        }

        roots.forEach(::walk)

        if (violations.isNotEmpty()) {
            fail("[$screenName] failed device UI audit (${violations.size} issues):\n" + violations.joinToString("\n"))
        }
    }
}
