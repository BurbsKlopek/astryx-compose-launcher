package com.astryxtv.composelauncher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.astryxtv.composelauncher.state.LauncherViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun A2uiSurfacesSection(
    vm: LauncherViewModel,
    modifier: Modifier = Modifier,
) {
    // Subscribe to A2UI updates
    @Suppress("UNUSED_VARIABLE")
    val rev = vm.a2uiRevision
    val surfaces = vm.a2ui.surfaces
    if (surfaces.isEmpty()) return

    val accent = vm.config.accent()
    val cardFill = vm.config.dockFill()

    Column(modifier = modifier) {
        surfaces.values.forEach { surface ->
            val root = surface.components["root"]
            val title = (root?.props?.get("title") as? String) ?: surface.surfaceId

            Spacer(Modifier.height(6.dp))
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))

            val orderedChildren = run {
                val declared = (root?.props?.get("children") as? List<*>)
                    ?.mapNotNull { id -> (id as? String)?.let { surface.components[it] } }
                    ?.filter { it.id != "root" }
                    .orEmpty()
                if (declared.isNotEmpty()) declared else surface.components.values.filter { it.id != "root" }
            }.take(24)

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                orderedChildren.forEach { comp ->
                    val cTitle = (comp.props["title"] as? String) ?: comp.component
                    val cVal = (comp.props["value"] as? String).orEmpty()
                    val cSub = (comp.props["subtitle"] as? String).orEmpty()

                    Box(
                        modifier = Modifier
                            .widthIn(min = 180.dp, max = 360.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(cardFill)
                            .border(1.dp, Color(255, 255, 255, 36), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Column {
                            Text(
                                text = cTitle,
                                fontSize = 12.sp,
                                color = Color(185, 200, 224),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (cVal.isNotEmpty()) {
                                Text(
                                    text = cVal,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (cSub.isNotEmpty()) {
                                Text(
                                    text = cSub,
                                    fontSize = 11.sp,
                                    color = accent,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
