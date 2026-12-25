package com.ytstudio.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class TdsColors(
    val isDark: Boolean,
    val canvas: Color,
    val card: Color,
    val subtle: Color,
    val control: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val blue500: Color = Color(0xFF3182F6),
    val blue600: Color = Color(0xFF2272EB),
    val blue50: Color,
    val red500: Color = Color(0xFFF04452),
    val red50: Color,
    val green600: Color = Color(0xFF02A85F),
    val green50: Color,
    val amber600: Color = Color(0xFFD97706),
    val amber50: Color,
)

val LightTdsColors = TdsColors(
    isDark = false,
    canvas = Color(0xFFF2F4F6),
    card = Color(0xFFFFFFFF),
    subtle = Color(0xFFF9FAFB),
    control = Color(0xFFF2F4F6),
    border = Color(0xFFE5E8EB),
    textPrimary = Color(0xFF191F28),
    textSecondary = Color(0xFF4E5968),
    textMuted = Color(0xFF8B95A1),
    blue50 = Color(0xFFE8F3FF),
    red50 = Color(0xFFFFEEEE),
    green50 = Color(0xFFE8FAF0),
    amber50 = Color(0xFFFFF7E6),
)

val DarkTdsColors = TdsColors(
    isDark = true,
    canvas = Color(0xFF101014),
    card = Color(0xFF1C1C23),
    subtle = Color(0xFF25252E),
    control = Color(0xFF2C2C36),
    border = Color(0x18FFFFFF),
    textPrimary = Color(0xFFF2F4F6),
    textSecondary = Color(0xFFC5CBD3),
    textMuted = Color(0xFF8B95A1),
    blue50 = Color(0x2A3182F6),
    red50 = Color(0x2AF04452),
    green50 = Color(0x2A02A85F),
    amber50 = Color(0x2AD97706),
)

val LocalTdsColors = staticCompositionLocalOf { LightTdsColors }

@Composable
fun YTStudioTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    val tds = if (darkTheme) DarkTdsColors else LightTdsColors
    val scheme = if (darkTheme) {
        darkColorScheme(
            primary = tds.blue500,
            background = tds.canvas,
            surface = tds.card,
            onPrimary = Color.White,
            onBackground = tds.textPrimary,
            onSurface = tds.textPrimary,
        )
    } else {
        lightColorScheme(
            primary = tds.blue500,
            background = tds.canvas,
            surface = tds.card,
            onPrimary = Color.White,
            onBackground = tds.textPrimary,
            onSurface = tds.textPrimary,
        )
    }
    CompositionLocalProvider(LocalTdsColors provides tds) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

@Composable
fun TdsCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val tds = LocalTdsColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = tds.card,
        shadowElevation = if (tds.isDark) 0.dp else 1.dp,
    ) {
        Column(modifier = Modifier.padding(padding), content = content)
    }
}

@Composable
fun TdsPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val tds = LocalTdsColors.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) 0.97f else 1f, label = "btnScale")

    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        interactionSource = interaction,
        modifier = modifier
            .height(52.dp)
            .scale(scale),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = tds.blue500,
            contentColor = Color.White,
            disabledContainerColor = tds.blue500.copy(alpha = 0.45f),
            disabledContentColor = Color.White.copy(alpha = 0.85f),
        ),
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp),
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                color = Color.White,
                strokeWidth = 2.2.dp,
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun TdsWeakButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    blueTint: Boolean = false,
    enabled: Boolean = true,
) {
    val tds = LocalTdsColors.current
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(11.dp),
        color = if (blueTint) tds.blue50 else tds.control,
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (blueTint) tds.blue500 else tds.textSecondary,
            )
        }
    }
}

@Composable
fun TdsChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tds = LocalTdsColors.current
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(11.dp),
        color = if (selected) tds.blue50 else tds.control,
        border = if (selected) BorderStroke(1.2.dp, tds.blue500.copy(alpha = 0.4f)) else null,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) tds.blue500 else tds.textSecondary,
        )
    }
}

@Composable
fun TdsSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val tds = LocalTdsColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = tds.textPrimary)
            if (subtitle != null) {
                Text(subtitle, fontSize = 12.sp, color = tds.textMuted)
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = tds.blue500,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = tds.border,
                uncheckedBorderColor = Color.Transparent,
            ),
        )
    }
}

@Composable
fun TdsSegmentedControl(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    disabledIndices: Set<Int> = emptySet(),
) {
    val tds = LocalTdsColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(tds.control)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            val enabled = idx !in disabledIndices
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .clickable(enabled = enabled) { onSelect(idx) },
                shape = RoundedCornerShape(11.dp),
                color = if (selected) tds.card else Color.Transparent,
                shadowElevation = if (selected && !tds.isDark) 2.dp else 0.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = when {
                            !enabled -> tds.textMuted.copy(alpha = 0.4f)
                            selected -> tds.textPrimary
                            else -> tds.textMuted
                        },
                    )
                }
            }
        }
    }
}
