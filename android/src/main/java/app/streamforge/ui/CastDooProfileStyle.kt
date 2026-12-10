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
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage

internal data class ProfileBanner(val id: String, val name: String, val colors: List<Color>, val pattern: Int, val free: Boolean)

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

internal data class ProfileAvatar(val id: String, val name: String, val bg: List<Color>, val free: Boolean, val art: DrawScope.() -> Unit)

private val AvInk = Color(0xFF2A2F4A)
private fun DrawScope.pt(x: Float, y: Float) = Offset(x * size.width, y * size.height)
private fun DrawScope.u(v: Float) = v * size.minDimension
private fun DrawScope.tri(a: Offset, b: Offset, c: Offset, color: Color) {
    val p = Path(); p.moveTo(a.x, a.y); p.lineTo(b.x, b.y); p.lineTo(c.x, c.y); p.close(); drawPath(p, color)
}
private fun DrawScope.eyes(y: Float = .5f, gap: Float = .12f, r: Float = .035f, color: Color = AvInk) {
    drawCircle(color, u(r), pt(.5f - gap, y)); drawCircle(color, u(r), pt(.5f + gap, y))
}

/** Little characters drawn in code, so there are no image files to ship. */
internal val profileAvatars = listOf(
    ProfileAvatar("robo", "Robo", listOf(Color(0xFF58B4E8), Color(0xFF3D7BE8)), true) {
        drawRoundRect(Color(0xFFEFF3FB), pt(.2f, .3f), Size(u(.6f), u(.46f)), CornerRadius(u(.09f)))
        drawLine(Color(0xFFEFF3FB), pt(.5f, .3f), pt(.5f, .18f), strokeWidth = u(.03f))
        drawCircle(Color(0xFFD96A9D), u(.045f), pt(.5f, .16f))
        drawCircle(Color(0xFF3D7BE8), u(.065f), pt(.37f, .5f)); drawCircle(Color(0xFF3D7BE8), u(.065f), pt(.63f, .5f))
        drawLine(AvInk, pt(.4f, .66f), pt(.6f, .66f), strokeWidth = u(.03f))
    },
    ProfileAvatar("kitty", "Kitty", listOf(Color(0xFFF5C6D8), Color(0xFFD96A9D)), true) {
        tri(pt(.24f, .42f), pt(.27f, .14f), pt(.46f, .3f), Color(0xFFFFF3E8)); tri(pt(.76f, .42f), pt(.73f, .14f), pt(.54f, .3f), Color(0xFFFFF3E8))
        drawCircle(Color(0xFFFFF3E8), u(.28f), pt(.5f, .56f))
        eyes(.54f, .11f, .04f)
        drawCircle(Color(0xFFD96A9D), u(.03f), pt(.5f, .64f))
        drawLine(AvInk.copy(alpha = .5f), pt(.22f, .62f), pt(.36f, .64f), strokeWidth = u(.012f)); drawLine(AvInk.copy(alpha = .5f), pt(.78f, .62f), pt(.64f, .64f), strokeWidth = u(.012f))
    },
    ProfileAvatar("ghosty", "Ghosty", listOf(Color(0xFF7C6BE0), Color(0xFF3D7BE8)), true) {
        drawCircle(Color.White, u(.26f), pt(.5f, .44f))
        drawRect(Color.White, pt(.24f, .44f), Size(u(.52f), u(.3f)))
        drawCircle(Color.White, u(.087f), pt(.33f, .74f)); drawCircle(Color.White, u(.087f), pt(.5f, .74f)); drawCircle(Color.White, u(.087f), pt(.67f, .74f))
        eyes(.44f, .1f, .04f); drawCircle(AvInk, u(.03f), pt(.5f, .56f))
    },
    ProfileAvatar("foxy", "Foxy", listOf(Color(0xFFFFD9A8), Color(0xFFE8754A)), true) {
        tri(pt(.22f, .44f), pt(.26f, .12f), pt(.46f, .32f), Color(0xFFE8754A)); tri(pt(.78f, .44f), pt(.74f, .12f), pt(.54f, .32f), Color(0xFFE8754A))
        drawCircle(Color(0xFFE8754A), u(.28f), pt(.5f, .55f))
        drawCircle(Color(0xFFFFF3E8), u(.14f), pt(.4f, .68f)); drawCircle(Color(0xFFFFF3E8), u(.14f), pt(.6f, .68f))
        eyes(.5f, .12f, .035f); drawCircle(AvInk, u(.04f), pt(.5f, .7f))
    },
    ProfileAvatar("pandy", "Pandy", listOf(Color(0xFFBFE8D2), Color(0xFF2FA878)), true) {
        drawCircle(AvInk, u(.1f), pt(.27f, .28f)); drawCircle(AvInk, u(.1f), pt(.73f, .28f))
        drawCircle(Color.White, u(.29f), pt(.5f, .53f))
        drawCircle(AvInk, u(.075f), pt(.38f, .5f)); drawCircle(AvInk, u(.075f), pt(.62f, .5f))
        drawCircle(Color.White, u(.022f), pt(.39f, .49f)); drawCircle(Color.White, u(.022f), pt(.61f, .49f))
        drawCircle(AvInk, u(.035f), pt(.5f, .64f))
    },
    ProfileAvatar("alien", "Zorp", listOf(Color(0xFF1B1F4B), Color(0xFF7C6BE0)), true) {
        drawOval(Color(0xFF7DDC9A), pt(.22f, .2f), Size(u(.56f), u(.62f)))
        drawOval(AvInk, pt(.29f, .4f), Size(u(.16f), u(.24f))); drawOval(AvInk, pt(.55f, .4f), Size(u(.16f), u(.24f)))
        drawCircle(Color.White, u(.02f), pt(.34f, .46f)); drawCircle(Color.White, u(.02f), pt(.6f, .46f))
        drawLine(AvInk, pt(.44f, .72f), pt(.56f, .72f), strokeWidth = u(.025f))
    },
    ProfileAvatar("astro", "Astro", listOf(Color(0xFF1B1F4B), Color(0xFF3D7BE8)), false) {
        drawCircle(Color(0xFFEFF3FB), u(.3f), pt(.5f, .5f))
        drawRoundRect(Color(0xFF22305E), pt(.28f, .38f), Size(u(.44f), u(.26f)), CornerRadius(u(.12f)))
        drawCircle(Color.White.copy(alpha = .75f), u(.03f), pt(.4f, .45f))
        drawCircle(Color(0xFFD96A9D), u(.03f), pt(.5f, .82f))
    },
    ProfileAvatar("ninja", "Ninja", listOf(Color(0xFFF5C6D8), Color(0xFFB03A6C)), false) {
        drawCircle(AvInk, u(.3f), pt(.5f, .52f))
        drawRoundRect(Color(0xFFFFD9B8), pt(.24f, .44f), Size(u(.52f), u(.18f)), CornerRadius(u(.08f)))
        eyes(.53f, .11f, .03f)
        drawLine(Color(0xFFD6598F), pt(.2f, .36f), pt(.8f, .36f), strokeWidth = u(.045f))
        drawLine(Color(0xFFD6598F), pt(.78f, .36f), pt(.92f, .46f), strokeWidth = u(.03f))
    },
    ProfileAvatar("octo", "Octo", listOf(Color(0xFFB8E2F5), Color(0xFF1763C6)), false) {
        drawCircle(Color(0xFFF58EDF), u(.27f), pt(.5f, .4f))
        drawCircle(Color(0xFFF58EDF), u(.075f), pt(.29f, .7f)); drawCircle(Color(0xFFF58EDF), u(.075f), pt(.43f, .75f))
        drawCircle(Color(0xFFF58EDF), u(.075f), pt(.57f, .75f)); drawCircle(Color(0xFFF58EDF), u(.075f), pt(.71f, .7f))
        eyes(.42f, .1f, .04f); drawLine(AvInk, pt(.45f, .54f), pt(.55f, .54f), strokeWidth = u(.02f))
    }
)

internal object CastDooProfileStyle {
    private const val PREFS = "castdoo_profile_style"
    var bannerId by mutableStateOf("castdoo")
    var avatarId by mutableStateOf("photo")
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        bannerId = prefs.getString("banner", "castdoo") ?: "castdoo"
        avatarId = prefs.getString("avatar", "photo") ?: "photo"
        loaded = true
    }

    fun selectBanner(context: Context, id: String) {
        bannerId = id
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("banner", id).apply()
    }

    fun selectAvatar(context: Context, id: String) {
        avatarId = id
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("avatar", id).apply()
    }

    val banner: ProfileBanner get() = profileBanners.firstOrNull { it.id == bannerId } ?: profileBanners.first()
    /** Null means use the account photo (Google or CastDoo). */
    val avatar: ProfileAvatar? get() = profileAvatars.firstOrNull { it.id == avatarId }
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
internal fun ProfileAvatarArt(avatar: ProfileAvatar, modifier: Modifier = Modifier) {
    Box(modifier.clip(CircleShape).background(Brush.linearGradient(avatar.bg))) {
        Canvas(Modifier.fillMaxSize()) { avatar.art(this) }
    }
}

/** One avatar everywhere: a chosen character wins, otherwise the account photo, otherwise the first letter. */
@Composable
internal fun CastDooAvatar(photoUrl: String?, name: String, modifier: Modifier = Modifier, letterSize: Int = 22) {
    val context = LocalContext.current
    remember { CastDooProfileStyle.load(context); 0 }
    val avatar = CastDooProfileStyle.avatar
    Box(modifier.clip(CircleShape).background(CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
        if (avatar != null) ProfileAvatarArt(avatar, Modifier.fillMaxSize())
        else if (!photoUrl.isNullOrBlank()) AsyncImage(model = photoUrl, contentDescription = "Profile photo", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Text(name.trim().firstOrNull()?.uppercase() ?: "C", color = CastDooPalette.Accent, fontSize = letterSize.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun CastDooProfileStyleDialog(membershipPlan: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    remember { CastDooProfileStyle.load(context); 0 }
    val paid = membershipPlan.lowercase() != "free"
    var note by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun syncPublicStyle() {
        scope.launch {
            runCatching { castDooSyncProfileStyle(context, CastDooProfileStyle.bannerId, CastDooProfileStyle.avatarId) }
                .onFailure { note = "Saved on this device. Public profile sync failed; try again when connected." }
        }
    }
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
                                        else { CastDooProfileStyle.selectBanner(context, banner.id); note = ""; syncPublicStyle() }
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
                Text("Avatar", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text("Pick a character, or keep your own photo. A character replaces your Google photo in CastDoo only.", color = CastDooPalette.Muted, fontSize = 11.sp)
                val options: List<ProfileAvatar?> = listOf<ProfileAvatar?>(null) + profileAvatars
                options.chunked(4).forEach { rowItems ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowItems.forEach { item ->
                            val locked = item != null && !item.free && !paid
                            val on = if (item == null) CastDooProfileStyle.avatar == null else CastDooProfileStyle.avatarId == item.id
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Box(
                                    Modifier.size(58.dp).clip(CircleShape)
                                        .border(if (on) 2.5.dp else 0.dp, if (on) CastDooPalette.Ink else Color.Transparent, CircleShape)
                                        .padding(3.dp).clip(CircleShape)
                                        .clickable {
                                            if (locked) note = "${item?.name} is a paid avatar. It unlocks with Plus or Studio."
                                            else { CastDooProfileStyle.selectAvatar(context, item?.id ?: "photo"); note = ""; syncPublicStyle() }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (item == null) Box(Modifier.fillMaxSize().background(CastDooPalette.BlueTint), contentAlignment = Alignment.Center) { Text("Photo", color = CastDooPalette.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                    else ProfileAvatarArt(item, Modifier.fillMaxSize())
                                    if (locked) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .35f)), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Outlined.Lock, contentDescription = "Locked", tint = Color.White, modifier = Modifier.size(18.dp))
                                    }
                                }
                                Text(item?.name ?: "My photo", color = CastDooPalette.Text, fontSize = 11.sp, maxLines = 1)
                            }
                        }
                        repeat(4 - rowItems.size) { Box(Modifier.weight(1f)) }
                    }
                }
                if (note.isNotBlank()) Text(note, color = CastDooPalette.Accent, fontSize = 12.sp)
                else Text("More banners and icons are coming. Some will be paid.", color = CastDooPalette.Muted, fontSize = 11.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TextButton(onClick = onDismiss) { Text("Done") } }
            }
        }
    }
}
