package app.streamforge.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun CastDooSubscriptionScreen(onBack: (() -> Unit)? = null) {
    var annual by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Outlined.ArrowBack, contentDescription = "Back", tint = CastDooPalette.Text)
                }
            }
            Column(Modifier.weight(1f)) {
                Text("Creator memberships", color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("Production tools for your live streams.", color = CastDooPalette.Muted, fontSize = 12.sp)
            }
        }

        Row(
            Modifier.fillMaxWidth().background(CastDooPalette.SurfaceRaised, RoundedCornerShape(14.dp)).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            BillingChoice("Monthly", !annual, Modifier.weight(1f)) { annual = false }
            BillingChoice("Yearly · save", annual, Modifier.weight(1f)) { annual = true }
        }

        CreatorPlanCard(
            name = "Creator Plus",
            description = "For creators who want a cleaner, more controlled live setup.",
            price = if (annual) "₹1,499" else "₹149",
            period = if (annual) "/ year" else "/ month",
            featured = true,
            features = listOf(
                "Remove CastDoo watermark from live streams",
                "Advanced stream quality presets",
                "Premium scenes, layouts and overlays",
                "Advanced recording controls",
                "Audio enhancement controls",
                "Creator performance insights",
                "Expanded AI assistant credits"
            )
        )

        CreatorPlanCard(
            name = "Creator Max",
            description = "More production control for creators who stream regularly.",
            price = if (annual) "₹2,999" else "₹299",
            period = if (annual) "/ year" else "/ month",
            featured = false,
            features = listOf(
                "Everything in Creator Plus",
                "Advanced multi-scene production",
                "Custom creator branding and animated overlays",
                "Deeper audience and stream analytics",
                "Advanced colour grading and audio controls",
                "Higher AI assistant credit allowance",
                "Early access to new creator tools",
                "Priority creator support"
            )
        )

        Surface(
            color = CastDooPalette.SurfaceRaised,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier.padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = CastDooPalette.Muted)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Membership checkout is not active yet", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "These are the planned creator plans. Purchasing and renewal will be enabled after billing is connected.",
                        color = CastDooPalette.Muted, fontSize = 11.sp, lineHeight = 16.sp
                    )
                }
            }
        }
        Text(
            "Streaming membership only. Core account, Party and community access stay free. Recordings never receive the free-tier watermark.",
            color = CastDooPalette.Muted, fontSize = 11.sp, lineHeight = 16.sp,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
    }
}

@Composable
private fun BillingChoice(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.height(40.dp),
        shape = RoundedCornerShape(11.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) CastDooPalette.Surface else CastDooPalette.SurfaceRaised,
            contentColor = CastDooPalette.Text
        ),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = if (selected) 1.dp else 0.dp)
    ) {
        Text(label, fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
    }
}

@Composable
private fun CreatorPlanCard(
    name: String,
    description: String,
    price: String,
    period: String,
    featured: Boolean,
    features: List<String>
) {
    Surface(
        color = CastDooPalette.Surface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(if (featured) 1.5.dp else 1.dp, if (featured) CastDooPalette.Accent else CastDooPalette.Rule),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(name, color = CastDooPalette.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(description, color = CastDooPalette.Muted, fontSize = 11.sp, lineHeight = 16.sp)
                }
                if (featured) {
                    Surface(color = CastDooPalette.BlueTint, shape = RoundedCornerShape(8.dp)) {
                        Text("POPULAR", color = CastDooPalette.Accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                    }
                }
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(price, color = CastDooPalette.Text, fontSize = 29.sp, fontWeight = FontWeight.Bold)
                Text(period, color = CastDooPalette.Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 4.dp))
            }
            Spacer(Modifier.height(1.dp))
            features.forEach { feature ->
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.Check, contentDescription = null, tint = CastDooPalette.Success, modifier = Modifier.padding(top = 1.dp))
                    Text(feature, color = CastDooPalette.Text, fontSize = 12.sp, lineHeight = 17.sp)
                }
            }
        }
    }
}
