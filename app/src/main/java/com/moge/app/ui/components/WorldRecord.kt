package com.moge.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moge.app.R
import com.moge.app.ui.localization.rememberAppStrings
import com.moge.app.ui.theme.MogeTheme
import com.moge.app.ui.theme.World

/** History and notebook share their index treatment, not their data or gestures. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WorldRecord(
    world: World, index: Int, modifier: Modifier, selected: Boolean, selecting: Boolean,
    category: String, title: String, snippet: String, time: String,
    chat: Boolean = false, saved: Boolean = false, cover: (@Composable () -> Unit)? = null,
    metadata: String = "",
    status: @Composable () -> Unit = {},
) {
    val c = MaterialTheme.colorScheme
    val shape = when (world) {
        World.Garden -> RoundedCornerShape(5.dp, 20.dp, 20.dp, 5.dp)
        World.Orbit, World.Form -> RectangleShape
        else -> MaterialTheme.shapes.medium
    }
    val fill = if (selected) c.primaryContainer else c.surface
    val finish = when (world) {
        World.Garden -> Modifier.background(fill, shape)
        World.Orbit -> Modifier.drawBehind {
            val x = 14.dp.toPx()
            val node = Offset(x, 28.dp.toPx())
            drawLine(c.outlineVariant, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
            drawCircle(c.background, 10.dp.toPx(), node)
            drawCircle(c.outlineVariant, 10.dp.toPx(), node, style = Stroke(1.dp.toPx()))
            drawCircle(c.secondary, 5.dp.toPx(), node, style = Stroke(1.dp.toPx()))
            if (selected) drawCircle(c.secondary, 3.dp.toPx(), node)
        }
        World.Form -> Modifier.drawBehind { drawLine(c.onBackground, Offset.Zero, Offset(size.width, 0f), 3.dp.toPx()) }
        World.Port -> Modifier.pixelFace(fill)
        World.Tide -> Modifier.glassFace(shape)
    }
    val focus = when {
        selected -> Modifier.background(c.primary.copy(.06f), shape).border(2.dp, c.primary, shape)
        MogeTheme.enhancedContrast && world != World.Orbit && world != World.Form -> Modifier.border(1.dp, c.outline, shape)
        else -> Modifier
    }
    Box(modifier.fillMaxWidth().heightIn(min = 48.dp).then(finish).then(focus)) {
        if (world == World.Garden) Box(Modifier.matchParentSize().clip(shape)) {
            val art = if (MogeTheme.paper.isChalk) R.drawable.world_index_night else R.drawable.world_index_day
            Image(painterResource(art), null, Modifier.fillMaxHeight().width(36.dp), contentScale = ContentScale.Crop,
                alignment = BiasAlignment((index % 3 - 1).toFloat(), 0f), alpha = .89f)
        }
        Row(Modifier.fillMaxWidth().padding(start = when (world) {
            World.Garden -> 51.dp; World.Orbit -> 35.dp; World.Form -> 2.dp; else -> 14.dp
        }, end = if (world == World.Form) 4.dp else 14.dp, top = 16.dp, bottom = 16.dp)) {
            if (world == World.Form) Text((index + 1).toString().padStart(2, '0'),
                modifier = Modifier.padding(end = 14.dp).clearAndSetSemantics {},
                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 30.sp, fontWeight = FontWeight.Black),
                color = if (index % 2 == 0) c.primary else c.secondary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (cover != null && world == World.Tide) cover()
                val divider = if (world != World.Port) Modifier else Modifier.drawBehind {
                    drawLine(c.outlineVariant, Offset(0f, size.height), Offset(size.width, size.height), 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx())))
                }.padding(bottom = 8.dp)
                Row(Modifier.fillMaxWidth().then(divider), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val icon = when {
                        chat -> Icons.AutoMirrored.Outlined.Chat
                        world == World.Garden -> Icons.Outlined.Eco
                        world == World.Orbit -> Icons.Outlined.Public
                        else -> Icons.Outlined.School
                    }
                    val label = if (chat) rememberAppStrings().text(R.string.ui_chat_3ddf6) else null
                    if (world == World.Port) {
                        WorldIcon(if (chat) WorldGlyph.Chat else WorldGlyph.Solve, icon, label, Modifier.size(21.dp), c.primary)
                    } else if (world != World.Form || chat) Icon(icon, label, Modifier.size(17.dp), tint = c.secondary)
                    Text(category, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                        color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (saved) Icon(Icons.Outlined.Bookmark, null, Modifier.size(16.dp), tint = c.primary)
                    if (selecting) Icon(if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                        null, Modifier.size(22.dp), tint = c.primary)
                }
                Text(title, style = if (world == World.Garden || world == World.Form) MaterialTheme.typography.titleLarge
                    else MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis, color = c.onSurface)
                if (cover != null && world != World.Tide) cover()
                if (snippet.isNotBlank() && snippet.trim() != title.trim()) Text(snippet, color = c.onSurfaceVariant, maxLines = 2,
                    style = if (world == World.Garden) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                    overflow = TextOverflow.Ellipsis)
                status()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(time, color = c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    if (metadata.isNotBlank()) Text(metadata, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
                }
            }
        }
    }
}
