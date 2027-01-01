package com.ksaetone.app

import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.util.lerp
import kotlin.math.abs

/**
 * A row of [labels] that slides under the finger and stops with one of them in the middle. That
 * one is large and bright, and the others get smaller and fainter towards the edges.
 *
 * [onSelect] is called as soon as another label comes to the middle, and when one is tapped. When
 * [selected] changes for another reason, the row slides there by itself. Labels must differ.
 */
@Composable
internal fun Wheel(
    labels: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    itemWidth: Dp,
    height: Dp,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    val list = rememberLazyListState(labels.indexOf(selected).coerceAtLeast(0))
    // Sliding to a label that was chosen elsewhere must not choose those on the way.
    var isSlidingItself by remember { mutableStateOf(false) }
    val newestLabels by rememberUpdatedState(labels)
    val newestSelected by rememberUpdatedState(selected)
    val newestOnSelect by rememberUpdatedState(onSelect)

    LaunchedEffect(list) {
        var isMovedByUser = false
        snapshotFlow { Triple(list.isScrollInProgress, isSlidingItself, list.middleLabel()) }
            .collect { (isScrolling, isSliding, label) ->
                if (isSliding) isMovedByUser = false else if (isScrolling) isMovedByUser = true
                if (isMovedByUser && label != null && label != newestSelected &&
                    label in newestLabels
                ) {
                    newestOnSelect(label)
                }
            }
    }
    LaunchedEffect(labels, selected) {
        // While the user slides the row, the selection follows the row and not the reverse.
        val isHeld = list.isScrollInProgress && !isSlidingItself
        if (isHeld || list.middleLabel() == selected) return@LaunchedEffect
        isSlidingItself = true
        try {
            list.animateScrollToItem(labels.indexOf(selected).coerceAtLeast(0))
        } finally {
            isSlidingItself = false
        }
    }

    BoxWithConstraints(modifier.fillMaxWidth().height(height)) {
        LazyRow(
            Modifier.selectableGroup(),
            list,
            // Lets the first and the last label reach the middle.
            contentPadding = PaddingValues(horizontal = (maxWidth - itemWidth) / 2),
            flingBehavior = rememberSnapFlingBehavior(list, SnapPosition.Center),
        ) {
            items(labels, key = { it }) { label ->
                Box(
                    Modifier
                        .width(itemWidth)
                        .fillMaxHeight()
                        .selectable(
                            selected = label == selected,
                            // The growing label shows the tap. A ripple would be a grey box.
                            interactionSource = null,
                            indication = null,
                            role = Role.RadioButton,
                        ) { onSelect(label) }
                        .graphicsLayer {
                            val distance = list.distanceFromMiddle(label)
                            val near = 1 - distance.coerceAtMost(1f)
                            val size = lerp(SIDE_SIZE, 1f, near)
                            scaleX = size
                            scaleY = size
                            alpha = if (distance < 1) {
                                lerp(SIDE_ALPHA, 1f, near)
                            } else {
                                (SIDE_ALPHA * (1.25f - distance / 4)).coerceAtLeast(EDGE_ALPHA)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, fontWeight = FontWeight.Bold, maxLines = 1, style = style)
                }
            }
        }
    }
}

private const val SIDE_SIZE = 0.62f
private const val SIDE_ALPHA = 0.55f
private const val EDGE_ALPHA = 0.15f

private fun LazyListState.middle(): Float =
    (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2f

private fun LazyListState.middleLabel(): String? =
    layoutInfo.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2f - middle()) }
        ?.key as String?

/** How many labels away from the middle [label] is, with parts of a label in between. */
private fun LazyListState.distanceFromMiddle(label: String): Float {
    val item = layoutInfo.visibleItemsInfo.find { it.key == label } ?: return Float.MAX_VALUE
    return abs(item.offset + item.size / 2f - middle()) / item.size
}
