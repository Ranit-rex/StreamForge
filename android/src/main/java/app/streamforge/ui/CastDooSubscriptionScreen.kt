package app.streamforge.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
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
        Modifier.fillMaxWidth().animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Go Plus", color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("More production control for your streams and recordings.", color = CastDooPalette.Muted, fontSize = 12.sp)
        }

        Row(
            Modifier.fillMaxWidth().background(CastDooPalette.SurfaceRaised, RoundedCornerShape(13.dp)).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            BillingChoice("Monthly", !annual, Modifier.weight(1f)) { annual = false }
            BillingChoice("Yearly", annual, Modifier.weight(1f)) { annual = true }
        }
        AnimatedVisibility(annual) {
            Text("Annual billing preview", color = CastDooPalette.Accent, fontSize = 10.sp, modifier = Modifier.padding(start = 3.dp))
        }

        CreatorPlanCard(
            name = "Creator Plus",
            description = "For creators who want more control.",
            price = if (annual) "₹1,499" else "₹149",
            period = if (annual) "per year" else "per month",
            featured = true,
            features = listOf(
                "Advanced stream quality presets",
                "Premium scenes, layouts and overlays",
                "Advanced recording controls",
                "Audio enhancement controls",
                "Expanded AI assistant credits"
            )
        )

        CreatorPlanCard(
            name = "Creator Max",
            description = "For creators who need more production options.",
            price = if (annual) "₹2,999" else "₹299",
            period = if (annual) "per year" else "per month",
            featured = false,
            features = listOf(
                "Everything in Creator Plus",
                "Advanced multi scene production",
                "Custom creator overlays",
                "Advanced colour grading controls",
                "Higher AI assistant credit allowance"
            )
        )

        Surface(
            color = CastDooPalette.SurfaceRaised,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(9.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = CastDooPalette.Muted, modifier = Modifier.padding(top = 1.dp))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Checkout is not active yet", color = CastDooPalette.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "These prices and plan details are a preview. Subscription purchase and renewal will appear here after billing is connected.",
                        color = CastDooPalette.Muted, fontSize = 10.sp, lineHeight = 15.sp
                    )
                }
            }
        }
        Text(
            "Core account, Party and community access remain free. Local recordings do not use a subscription watermark.",
            color = CastDooPalette.Muted, fontSize = 10.sp, lineHeight = 15.sp,
            modifier = Modifier.padding(horizontal = 2.dp)
        )
        if (onBack != null) {
            Text("Back", color = CastDooPalette.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(onClick = onBack).padding(vertical = 6.dp))
        }
    }
}

@Composable
private fun BillingChoice(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        color = if (selected) CastDooPalette.Surface else CastDooPalette.SurfaceRaised,
        shape = RoundedCornerShape(10.dp),
        border = if (selected) BorderStroke(1.dp, CastDooPalette.Rule) else null,
        modifier = modifier.height(38.dp).clickable(onClick = onClick),
        contentColor = CastDooPalette.Text
    ) {
        androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
            Text(label, fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
        }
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
        shape = RoundedCornerShape(17.dp),
        border = BorderStroke(if (featured) 1.5.dp else 1.dp, if (featured) CastDooPalette.Accent else CastDooPalette.Rule),
        modifier = Modifier.fillMaxWidth().animateContentSize()
    ) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(name, color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(description, color = CastDooPalette.Muted, fontSize = 10.sp)
                }
                if (featured) {
                    Surface(color = CastDooPalette.BlueTint, shape = RoundedCornerShape(7.dp)) {
                        Text("POPULAR", color = CastDooPalette.Accent, fontSize = 8.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp))
                    }
                }
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(price, color = CastDooPalette.Text, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                Text(period, color = CastDooPalette.Muted, fontSize = 10.sp, modifier = Modifier.padding(bottom = 4.dp))
            }
            Spacer(Modifier.height(1.dp))
            features.forEach { feature ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(Icons.Outlined.Check, contentDescription = null, tint = CastDooPalette.Success, modifier = Modifier.size(15.dp))
                    Text(feature, color = CastDooPalette.Text, fontSize = 11.sp, lineHeight = 15.sp)
                }
            }
        }
    }
}
