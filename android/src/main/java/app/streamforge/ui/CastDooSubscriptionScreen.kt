package app.streamforge.ui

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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class PlusBillingPlan(
    val id: String,
    val title: String,
    val price: String,
    val perMonth: String,
    val saving: String,
    val duration: String
)

@Composable
fun CastDooSubscriptionScreen(onBack: (() -> Unit)? = null) {
    val plans = listOf(
        PlusBillingPlan("monthly", "1 month", "₹349", "₹349 / month", "Flexible billing", "Renews monthly"),
        PlusBillingPlan("quarterly", "3 months", "₹899", "₹299.67 / month", "Save ₹148", "Renews every 3 months"),
        PlusBillingPlan("half-yearly", "6 months", "₹1,599", "₹266.50 / month", "Save ₹495", "Renews every 6 months"),
        PlusBillingPlan("yearly", "Yearly", "₹2,499", "₹208.25 / month", "Save ₹1,689", "Renews yearly")
    )
    var selectedPlan by remember { mutableIntStateOf(3) }
    val selected = plans[selectedPlan]

    Column(
        Modifier.fillMaxWidth().animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("CastDoo Plus", color = CastDooPalette.Text, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text("More control for every stream and recording.", color = CastDooPalette.Muted, fontSize = 12.sp)
        }

        Surface(
            color = CastDooPalette.BlueTint,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("PLUS MEMBERSHIP", color = CastDooPalette.Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    Text("One plan · Four durations", color = CastDooPalette.Accent, fontSize = 9.sp, fontWeight = FontWeight.Medium)
                }
                Text("Create with more control.", color = CastDooPalette.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Unlock premium creator tools while keeping core CastDoo access free.", color = CastDooPalette.Muted, fontSize = 11.sp, lineHeight = 16.sp)
            }
        }

        Text("Choose your billing period", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        plans.chunked(2).forEach { rowPlans ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowPlans.forEach { plan ->
                    val index = plans.indexOf(plan)
                    val active = selectedPlan == index
                    Surface(
                        color = if (active) CastDooPalette.BlueTint else CastDooPalette.Surface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(if (active) 1.5.dp else 1.dp, if (active) CastDooPalette.Accent else CastDooPalette.Rule),
                        modifier = Modifier.weight(1f).clickable { selectedPlan = index }
                    ) {
                        Column(Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(plan.title, color = CastDooPalette.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                if (active) Icon(Icons.Outlined.Check, contentDescription = "Selected", tint = CastDooPalette.Accent, modifier = Modifier.size(15.dp))
                            }
                            Text(plan.price, color = CastDooPalette.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                            Text(plan.perMonth, color = CastDooPalette.Muted, fontSize = 9.sp)
                            Text(plan.saving, color = if (index == 0) CastDooPalette.Muted else CastDooPalette.Success, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                if (rowPlans.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        Surface(
            color = CastDooPalette.Surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, CastDooPalette.Rule),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Your selection", color = CastDooPalette.Muted, fontSize = 10.sp)
                        Text("CastDoo Plus · ${selected.title}", color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(selected.price, color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(selected.duration, color = CastDooPalette.Muted, fontSize = 9.sp)
                    }
                }
                Text(selected.perMonth + " · " + selected.saving, color = CastDooPalette.Accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(Icons.Outlined.Check, contentDescription = null, tint = CastDooPalette.Success, modifier = Modifier.size(15.dp))
                    Text("Premium creator tools and production controls", color = CastDooPalette.Text, fontSize = 11.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(Icons.Outlined.Check, contentDescription = null, tint = CastDooPalette.Success, modifier = Modifier.size(15.dp))
                    Text("Cancel or manage renewal through Google Play", color = CastDooPalette.Text, fontSize = 11.sp)
                }
            }
        }

        Surface(color = CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(13.dp), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = CastDooPalette.Muted, modifier = Modifier.padding(top = 1.dp))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Google Play billing setup pending", color = CastDooPalette.Text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "These are the planned CastDoo Plus prices. Purchase and restore will be enabled after Play Billing is connected and verified.",
                        color = CastDooPalette.Muted, fontSize = 10.sp, lineHeight = 15.sp
                    )
                }
            }
        }
        Button(
            onClick = {},
            enabled = false,
            modifier = Modifier.fillMaxWidth().height(46.dp),
            shape = RoundedCornerShape(13.dp),
            colors = ButtonDefaults.buttonColors(containerColor = CastDooPalette.Accent, disabledContainerColor = CastDooPalette.Accent.copy(alpha = .35f))
        ) {
            Text("Continue with Plus", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Text("Core CastDoo account, Party and community access remain free.", color = CastDooPalette.Muted, fontSize = 10.sp, lineHeight = 14.sp)
        if (onBack != null) {
            Text("Back", color = CastDooPalette.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(onClick = onBack).padding(vertical = 5.dp))
        }
    }
}
