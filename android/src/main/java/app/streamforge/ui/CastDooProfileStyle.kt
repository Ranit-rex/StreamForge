package app.streamforge.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MicNone
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.RocketLaunch
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

internal data class ProfileBanner(val id: String, val name: String, val colors: List<Color>, val pattern: Int, val free: Boolean)
internal data class ProfileIcon(val id: String, val name: String, val icon: ImageVector, val color: Color, val free: Boolean)

/** Free styles are open to everyone. The rest are shown locked and open up with a paid plan. */
internal val profileBanners = listOf(
    ProfileBanner("castdoo", "CastDoo", listOf(Color(0xFF3D7BE8), Color(0xFFD96A9D)), 1, true),
    ProfileBanner("sunrise", "Sunrise", listOf(Color(0xFFF5A06A), Color(0xFFD96A9D)), 4, true),
    ProfileBanner("ocean", "Ocean", listOf(Color(0xFF1763C6), Color(0xFF58B4E8)), 4, true),
    ProfileBanner("aurora", "Aurora", listOf(Color(0xFF2FA878), Color(0xFF3D7BE8)), 1, true),
    ProfileBanner("dusk", "Dusk", listOf(Color(0xFF7C6BE0), Color(0xFFD96A9D)), 3, true),
    ProfileBanner("mint", "Mint", listOf(Color(0xFF58C9A5), Color(0xFF3D7BE8)), 2, true),
    ProfileBanner("berry", "Berry", listOf(Color(0xFFB03A6C), Color(0xFF7C6BE0)), 3, true),
    ProfileBanner("graphite", "Graphite", listOf(Color(0xFF53668A), Color(0xFF8EA2C4)), 2, true),
    ProfileBanner("neon", "Neon", listOf(Color(0xFF00B8E6), Color(0xFFB400FF)), 2, false),
    ProfileBanner("galaxy", "Galaxy", listOf(Color(0xFF1B1F4B), Color(0xFF7C6BE0)), 3, false),
    ProfileBanner("gold", "Golden hour", listOf(Color(0xFFF2B94B), Color(0xFFE8754A)), 4, false),
    ProfileBanner("holo", "Holo", listOf(Color(0xFF8EF5E3), Color(0xFFF58EDF)), 1, false)
)

internal val profileIcons = listOf(
    ProfileIcon("mic", "Mic", Icons.Outlined.MicNone, Color(0xFF3D7BE8), true),
    ProfileIcon("game", "Gamer", Icons.Outlined.SportsEsports, Color(0xFF7C6BE0), true),
    ProfileIcon("music", "Music", Icons.Outlined.MusicNote, Color(0xFFD96A9D), true),
    ProfileIcon("star", "Star", Icons.Outlined.Star, Color(0xFFF2B94B), true),
    ProfileIcon("bolt", "Bolt", Icons.Outlined.Bolt, Color(0xFFE8754A), true),
    ProfileIcon("heart", "Heart", Icons.Outlined.Favorite, Color(0xFFD6598F), true),
    ProfileIcon("rocket", "Rocket", Icons.Outlined.RocketLaunch, Color(0xFF1763C6), false),
    ProfileIcon("movie", "Cinema", Icons.Outlined.Movie, Color(0xFF2FA878), false),
    ProfileIcon("pets", "Buddy", Icons.Outlined.Pets, Color(0xFFB03A6C), false)
)

internal object CastDooProfileStyle {
    private const val PREFS = "castdoo_profile_style"
    var bannerId by mutableStateOf("castdoo")
    var iconId by mutableStateOf("mic")
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        bannerId = prefs.getString("banner", "castdoo") ?: "castdoo"
        iconId = prefs.getString("icon", "mic") ?: "mic"
        loaded = true
    }

    fun selectBanner(context: Context, id: String) {
        bannerId = id
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("banner", id).apply()
    }

    fun selectIcon(context: Context, id: String) {
        iconId = id
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("icon", id).apply()
    }

    val banner: ProfileBanner get() = profileBanners.firstOrNull { it.id == bannerId } ?: profileBanners.first()
    val icon: ProfileIcon get() = profileIcons.firstOrNull { it.id == iconId } ?: profileIcons.first()
}

/** Banner art: the gradient plus one soft pattern, drawn without any image files. */
@Composable
internal fun ProfileBannerArt(banner: ProfileBanner, modifier: Modifier = Modifier) {
    Canvas(modifier.background(Brush.linearGradient(banner.colors))) {
        val ink = Color.White.copy(alpha = .13f)
        when (banner.pattern) {
            1 -> {
                drawCircle(ink, radius = size.height * .85f, center = Offset(size.width * .86f, size.height * .1f))
                drawCircle(ink.copy(alpha = .09f), radius = size.height * .5f, center = Offset(size.width * .1f, size.height * .95f))
            }
            2 -> {
                val step = size.height * .42f
                var x = -size.height
                while (x < size.width) {
                    drawLine(ink, Offset(x, size.height), Offset(x + size.height, 0f), strokeWidth = size.height * .12f)
                    x += step
                }
            }
            3 -> {
                val gap = size.height * .22f
                var y = gap / 2
                var row = 0
                while (y < size.height) {
                    var x = if (row % 2 == 0) gap / 2 else gap
                    while (x < size.width) { drawCircle(ink, radius = size.height * .03f, center = Offset(x, y)); x += gap * 1.6f }
                    y += gap; row++
                }
            }
            4 -> {
                for (i in 0 until 3) {
                    val base = size.height * (.55f + i * .2f)
                    var x = 0f
                    while (x < size.width) {
                        drawCircle(ink.copy(alpha = .10f), radius = size.height * .35f, center = Offset(x, base))
                        x += size.height * .55f
                    }
                }
            }
        }
    }
}

@Composable
internal fun CastDooProfileStyleDialog(membershipPlan: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    remember { CastDooProfileStyle.load(context); 0 }
    val paid = membershipPlan.lowercase() != "free"
    var note by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp), color = CastDooPalette.Surface) {
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Profile style", color = CastDooPalette.Text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                ProfileBannerArt(CastDooProfileStyle.banner, Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(16.dp)))
                Text("Banner", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                profileBanners.chunked(3).forEach { rowItems ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowItems.forEach { banner ->
                            val locked = !banner.free && !paid
                            val on = CastDooProfileStyle.bannerId == banner.id
                            Box(
                                Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(12.dp))
                                    .border(if (on) 2.dp else 0.dp, if (on) CastDooPalette.Ink else Color.Transparent, RoundedCornerShape(12.dp))
                                    .clickable {
                                        if (locked) note = "${banner.name} is a paid banner. It unlocks with Plus or Studio."
                                        else { CastDooProfileStyle.selectBanner(context, banner.id); note = "" }
                                    }
                            ) {
                                ProfileBannerArt(banner, Modifier.fillMaxSize())
                                Text(banner.name, Modifier.align(Alignment.BottomStart).padding(6.dp), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                if (locked) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .30f)), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Outlined.Lock, contentDescription = "Locked", tint = Color.White, modifier = Modifier.size(18.dp))
                                } else if (on) Icon(Icons.Outlined.Check, contentDescription = "Selected", tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(16.dp))
                            }
                        }
                        repeat(3 - rowItems.size) { Box(Modifier.weight(1f)) }
                    }
                }
                Text("Icon (shown when you have no photo)", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                profileIcons.chunked(5).forEach { rowItems ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowItems.forEach { item ->
                            val locked = !item.free && !paid
                            val on = CastDooProfileStyle.iconId == item.id
                            Box(
                                Modifier.weight(1f).height(48.dp).clip(CircleShape)
                                    .background(item.color.copy(alpha = if (locked) .10f else .18f))
                                    .border(if (on) 2.dp else 0.dp, if (on) item.color else Color.Transparent, CircleShape)
                                    .clickable {
                                        if (locked) note = "${item.name} is a paid icon. It unlocks with Plus or Studio."
                                        else { CastDooProfileStyle.selectIcon(context, item.id); note = "" }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(if (locked) Icons.Outlined.Lock else item.icon, contentDescription = item.name, tint = if (locked) CastDooPalette.Muted else item.color, modifier = Modifier.size(22.dp))
                            }
                        }
                        repeat(5 - rowItems.size) { Box(Modifier.weight(1f)) }
                    }
                }
                if (note.isNotBlank()) Text(note, color = CastDooPalette.Accent, fontSize = 12.sp)
                else Text("More banners and icons are coming. Some will be paid.", color = CastDooPalette.Muted, fontSize = 11.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton(onClick = onDismiss) { Text("Done") } }
            }
        }
    }
}
