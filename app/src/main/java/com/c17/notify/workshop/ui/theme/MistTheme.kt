package com.c17.notify.workshop.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.c17.notify.workshop.ui.component.glass.GlassIcons
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text

/** Mist Blue palette used by the re25.3 UI direction. */
data class MistColors(
    val background: Color,
    val backgroundAlt: Color,
    val card: Color,
    val cardBorder: Color,
    val text: Color,
    val subText: Color,
    val accent: Color,
    val accentSoft: Color,
    val heroStart: Color,
    val heroEnd: Color,
    val heroInk: Color,
    val heroSub: Color,
    val success: Color,
    val navBackground: Color,
    val navSelected: Color,
    val navIcon: Color,
    val chipBackground: Color,
    val divider: Color,
)

val MistLightColors = MistColors(
    background = Color(0xFFF3F6FC),
    backgroundAlt = Color(0xFFEBF1FC),
    card = Color(0xFFFFFFFF),
    cardBorder = Color(0xFFE9EDF5),
    text = Color(0xFF182338),
    subText = Color(0xFF68758A),
    accent = Color(0xFF375FED),
    accentSoft = Color(0xFFE6EDFF),
    heroStart = Color(0xFFDCE8FF),
    heroEnd = Color(0xFFF1F6FF),
    heroInk = Color(0xFF193266),
    heroSub = Color(0xFF2C4B68),
    success = Color(0xFF138367),
    navBackground = Color(0xF5FFFFFF),
    navSelected = Color(0xFFE6EDFF),
    navIcon = Color(0xFF778294),
    chipBackground = Color(0xFFE8EDF7),
    divider = Color(0xFFE9EDF5),
)

val MistDarkColors = MistColors(
    background = Color(0xFF0F1522),
    backgroundAlt = Color(0xFF131B2B),
    card = Color(0xFF171F30),
    cardBorder = Color(0xFF283247),
    text = Color(0xFFF1F5FF),
    subText = Color(0xFF99A6BD),
    accent = Color(0xFF7C9BFF),
    accentSoft = Color(0xFF25345A),
    heroStart = Color(0xFF273B66),
    heroEnd = Color(0xFF17243F),
    heroInk = Color(0xFFF4F7FF),
    heroSub = Color(0xFFD4DFFF),
    success = Color(0xFF5CD69A),
    navBackground = Color(0xF21A2335),
    navSelected = Color(0xFF2A3963),
    navIcon = Color(0xFFA5B2CB),
    chipBackground = Color(0xFF202B42),
    divider = Color(0xFF2A344A),
)

val LocalMistColors = staticCompositionLocalOf { MistLightColors }

@Composable
fun mistColors(): MistColors = LocalMistColors.current

@Composable
fun MistCard(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(23.dp),
    contentPadding: Dp = 0.dp,
    containerColor: Color? = null,
    borderColor: Color? = null,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = mistColors()
    Box(
        modifier = modifier
            .clip(shape)
            .background(containerColor ?: colors.card)
            .border(1.dp, borderColor ?: colors.cardBorder, shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(contentPadding),
        content = content,
    )
}

@Composable
fun MistSectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
) {
    val colors = mistColors()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = colors.text,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        if (!trailing.isNullOrBlank()) {
            Text(text = trailing, color = colors.subText, fontSize = 12.sp)
        }
    }
}

@Composable
fun MistToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
) {
    val colors = mistColors()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (enabled) colors.text else colors.subText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            if (!summary.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(text = summary, color = colors.subText, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

@Composable
fun MistArrowRow(
    title: String,
    value: String = "",
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val colors = mistColors()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            leadingIcon()
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (enabled) colors.text else colors.subText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
            if (!summary.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = summary,
                    color = colors.subText,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (value.isNotBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = value,
                color = colors.subText,
                fontSize = 12.sp,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = GlassIcons.ChevronForward,
            contentDescription = null,
            tint = colors.subText,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
fun MistInfoRow(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
) {
    val colors = mistColors()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (!summary.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(text = summary, color = colors.subText, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            color = colors.subText,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun MistDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .height(1.dp)
            .background(mistColors().divider),
    )
}

@Composable
fun MistDialog(
    show: Boolean,
    title: String,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!show) return
    val colors = mistColors()
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(colors.card)
                .border(1.dp, colors.cardBorder, RoundedCornerShape(26.dp))
                .padding(22.dp),
        ) {
            Text(
                text = title,
                color = colors.text,
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
fun MistDialogButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
) {
    val colors = mistColors()
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (primary) colors.accent else colors.accentSoft)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (primary) Color.White else colors.accent,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
fun MistTopBar(
    title: String,
    subtitle: String = "",
    showBack: Boolean = false,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = mistColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 22.dp, end = 18.dp, top = 14.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showBack) {
            navigationIcon()
            Spacer(Modifier.width(10.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.text,
                fontSize = if (showBack) 24.sp else 30.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = colors.subText,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = actions,
        )
    }
}
