package io.frontierlabs.namaz

import android.content.Context
import android.content.res.Configuration
import android.view.Window
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import io.frontierlabs.namaz.core.*
import java.time.LocalDate

private val LocalDarkMode = staticCompositionLocalOf { false }
internal val LocalPaletteContext = staticCompositionLocalOf<Context> { error("Missing NamazTheme") }
internal val darkMode @Composable get() = LocalDarkMode.current

@Composable
internal fun themeColor(@ColorRes id: Int) =
    Color(ContextCompat.getColor(LocalPaletteContext.current, id))
internal val rtl @Composable get() = LocalLayoutDirection.current == LayoutDirection.Rtl
internal val GOLD @Composable get() = MaterialTheme.colorScheme.secondary
internal val GOLD_DIM @Composable get() = GOLD.copy(alpha = .86f)
internal val GREEN @Composable get() = MaterialTheme.colorScheme.primary
internal val MUTED @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val FAINT @Composable get() = MaterialTheme.colorScheme.outlineVariant
internal val FAINT2 @Composable get() = MUTED.copy(alpha = .48f)
internal val RED @Composable get() = MaterialTheme.colorScheme.error
internal val AMBER @Composable get() = if (darkMode) Color(0xFFFFAF79) else Color(0xFF914414)
internal val CARD @Composable get() = MaterialTheme.colorScheme.surface
internal val STROKE @Composable get() = FAINT
internal val PAPER @Composable get() = MaterialTheme.colorScheme.background
internal val INK @Composable get() = MaterialTheme.colorScheme.onBackground
internal val ACTIVE @Composable get() = MaterialTheme.colorScheme.primaryContainer
internal val R20 = RoundedCornerShape(22.dp)
internal val R16 = RoundedCornerShape(16.dp)
internal val R12 = RoundedCornerShape(12.dp)

@OptIn(ExperimentalTextApi::class)
private fun family(id: Int) = FontFamily(
    listOf(400, 500, 600, 700).map { weight ->
        Font(id, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
    }
)

internal val Sans = family(R.font.dm_sans)
private val Serif = family(R.font.lora)
internal val Urdu = family(R.font.noto_sans_arabic)
internal val displayFont @Composable get() = if (rtl) Urdu else if (darkMode) Sans else Serif

@Composable
fun NamazTheme(mode: ThemeMode, window: Window, content: @Composable () -> Unit) {
    val dark = mode.isDark(isSystemInDarkTheme())
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val palette = remember(context, configuration, dark) {
        val nightMode = if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        // Keep this override local to colors/artwork; leave the Activity,
        // launcher and home-screen widget on Android's configuration.
        context.createConfigurationContext(Configuration(configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
        })
    }
    SideEffect {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    val base = if (dark) darkColorScheme() else lightColorScheme()
    fun paletteColor(@ColorRes id: Int) = Color(ContextCompat.getColor(palette, id))
    val text = paletteColor(R.color.w_text)
    val surface = paletteColor(R.color.card)
    val primary = paletteColor(R.color.w_green)
    val colors = base.copy(
        background = paletteColor(R.color.page), onBackground = text,
        surface = surface, onSurface = text, surfaceTint = Color.Transparent,
        surfaceContainerHigh = surface, surfaceContainerHighest = paletteColor(R.color.active),
        surfaceVariant = paletteColor(R.color.active), onSurfaceVariant = paletteColor(R.color.w_muted),
        primary = primary, onPrimary = paletteColor(R.color.w_ink),
        primaryContainer = paletteColor(R.color.active), onPrimaryContainer = text,
        secondary = paletteColor(R.color.w_gold), secondaryContainer = paletteColor(R.color.active),
        outline = paletteColor(R.color.w_muted), outlineVariant = paletteColor(R.color.edge),
        error = paletteColor(R.color.w_red),
    )
    val body = TextStyle(fontFamily = Sans, fontSize = 15.sp, letterSpacing = 0.sp)
    MaterialTheme(
        colorScheme = colors,
        typography = Typography(
            bodyLarge = body, bodyMedium = body.copy(fontSize = 14.sp),
            labelLarge = body.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            headlineSmall = body.copy(fontSize = 21.sp, fontWeight = FontWeight.Bold),
        ),
    ) {
        Surface(Modifier.fillMaxSize(), color = colors.background, contentColor = text) {
            CompositionLocalProvider(LocalDarkMode provides dark, LocalPaletteContext provides palette) {
                content()
            }
        }
    }
}

@Composable
internal fun Language(lang: Lang, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalStr provides Strings.of(lang),
        LocalLayoutDirection provides if (lang.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
    ) {
        val font = if (lang.rtl) Urdu else Sans
        val type = MaterialTheme.typography
        MaterialTheme(typography = type.copy(
            bodyLarge = type.bodyLarge.copy(fontFamily = font),
            bodyMedium = type.bodyMedium.copy(fontFamily = font),
            labelLarge = type.labelLarge.copy(fontFamily = font),
            headlineSmall = type.headlineSmall.copy(fontFamily = font),
        ), content = content)
    }
}

@Composable
internal fun Panel(
    modifier: Modifier = Modifier,
    fill: Color = CARD,
    stroke: Color = STROKE,
    shape: Shape = R20,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.clip(shape).background(fill).border(1.dp, stroke, shape), content = content)
}

@Composable
internal fun Glyph(
    @DrawableRes id: Int, size: Int = 22, color: Color = LocalContentColor.current,
    label: String? = null, modifier: Modifier = Modifier,
) {
    Icon(painterResource(id), label, modifier.size(size.dp), tint = color)
}

@Composable
internal fun Heading(text: String, modifier: Modifier = Modifier, size: Int = 21) {
    Text(text, modifier, fontFamily = displayFont, fontSize = size.sp,
        fontWeight = if (darkMode) FontWeight.Bold else FontWeight.SemiBold,
        letterSpacing = if (rtl) 0.sp else (-.6).sp)
}

@Composable
internal fun Landscape(modifier: Modifier, crop: Boolean = true) {
    Image(
        painterResource(if (darkMode) R.drawable.twilight else R.drawable.dawn), contentDescription = null,
        modifier = modifier.scale(if (rtl) -1f else 1f, 1f),
        contentScale = if (crop) ContentScale.Crop else ContentScale.FillBounds,
        alignment = AbsoluteAlignment.CenterRight,
    )
}

@Composable
internal fun CityHeader(
    city: City, lang: Lang, date: LocalDate, hijri: HijriDate,
    onCity: () -> Unit, onSettings: () -> Unit,
) {
    val s = LocalStr.current
    val month = Strings.monthName(lang, date.monthValue)
    val gregorian = "${Strings.weekdayShort(lang, date.dayOfWeek.value % 7)}, " +
        "${date.dayOfMonth} ${if (lang.rtl) month else month.take(3)}"
    val islamic = "${hijri.day} ${Strings.hijriMonth(lang, hijri.month)} ${hijri.year}"
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clip(R12).clickable(onClickLabel = s.tapToChange, onClick = onCity)
            .heightIn(min = 52.dp).padding(horizontal = 3.dp), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Glyph(R.drawable.ic_pin, 19, if (darkMode) GOLD else GREEN)
                Text(Strings.cityName(lang, city.name), Modifier.weight(1f, fill = false),
                    fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Glyph(R.drawable.ic_down, 16)
            }
            Text("$gregorian  ·  $islamic${if (lang.rtl) "ھ" else " AH"}",
                fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = MUTED)
        }
        IconButton(onClick = onSettings) {
            Box(Modifier.size(42.dp).background(CARD.copy(alpha = .76f), CircleShape)
                .border(1.dp, FAINT, CircleShape), contentAlignment = Alignment.Center) {
                Glyph(R.drawable.ic_gear, 21, label = s.settings)
            }
        }
    }
}

@Composable
internal fun BottomTabs(selected: Int, onSelect: (Int) -> Unit) {
    val s = LocalStr.current
    val icons = listOf(R.drawable.ic_home, R.drawable.ic_calendar, R.drawable.ic_book, R.drawable.ic_qibla, R.drawable.ic_more)
    Row(
        Modifier.fillMaxWidth().background(themeColor(R.color.bar)).navigationBarsPadding()
            .selectableGroup().padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        listOf(s.tabToday, s.tabMonth, s.tabQuran, s.tabQibla, s.tabMore).forEachIndexed { i, label ->
            val on = selected == i
            val tint = if (!on) MUTED else if (darkMode) GOLD else GREEN
            Column(
                Modifier.weight(1f).clip(R16).selectable(on, role = Role.Tab, onClick = { onSelect(i) })
                    .heightIn(min = 54.dp).padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                Glyph(icons[i], 23, tint)
                Text(label, color = tint, fontSize = if (rtl) 13.sp else 12.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}
