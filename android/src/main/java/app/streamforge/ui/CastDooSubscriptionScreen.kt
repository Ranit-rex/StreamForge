package app.streamforge.ui

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun CastDooSubscriptionScreen(onBack: (() -> Unit)? = null) {
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        context.getSharedPreferences("castdoo_demo_subscription", Context.MODE_PRIVATE).edit()
            .putString("active_plan", "free")
            .putLong("expires_at", 0L)
            .putBoolean("demo_entitlement", false)
            .apply()
    }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Outlined.ArrowBack, contentDescription = "Back")
                }
            }
            Column(Modifier.weight(1f)) {
                Text("CastDoo membership", color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("No paid plans are active", color = CastDooPalette.Muted, fontSize = 12.sp)
            }
        }

        Surface(
            color = CastDooPalette.Surface,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(1.dp, CastDooPalette.Rule),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(color = CastDooPalette.BlueTint, shape = RoundedCornerShape(14.dp)) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = CastDooPalette.Accent)
                        Text("Everything is free", color = CastDooPalette.Text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                }
                Text("Create, stream, record and hang out without a subscription.", color = CastDooPalette.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    "All CastDoo features are currently available for free. No feature is locked behind a paid plan.",
                    color = CastDooPalette.Muted, fontSize = 13.sp, lineHeight = 19.sp
                )
                Spacer(Modifier.height(2.dp))
                listOf(
                    "Streaming and recording",
                    "Creator profiles and customization",
                    "Friends, chat and Party rooms",
                    "Studio and creator tools"
                ).forEach { feature ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = CastDooPalette.Success)
                        Text(feature, color = CastDooPalette.Text, fontSize = 13.sp)
                    }
                }
            }
        }

        Surface(
            color = CastDooPalette.SurfaceRaised,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier.padding(15.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = CastDooPalette.Muted)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Subscriptions are locked for now", color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Subscriptions will be introduced later. You do not need to pay to use CastDoo today.", color = CastDooPalette.Muted, fontSize = 12.sp, lineHeight = 17.sp)
                }
            }
        }
    }
}
