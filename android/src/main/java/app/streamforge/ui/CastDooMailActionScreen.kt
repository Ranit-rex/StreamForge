package app.streamforge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun CastDooMailActionScreen(
    kind: String,
    email: String,
    isSending: Boolean,
    status: String,
    onResend: () -> Unit,
    onBack: () -> Unit
) {
    val verification = kind == "verify"
    Surface(Modifier.fillMaxSize(), color = CastDooPalette.LightBackground, shape = RoundedCornerShape(0.dp)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            CastDooWordmark(fontSize = 30.sp, animated = false)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.size(108.dp).clip(CircleShape).background(CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
                    Text(if (verification) "✉" else "↻", color = CastDooPalette.Accent, fontSize = 46.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (verification) "Check your email" else "Reset your password", color = CastDooPalette.Text, fontSize = 27.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Text(
                    if (verification) "We sent a verification link to activate your CastDoo account."
                    else "If an email and password account exists, a secure reset link is on its way.",
                    color = CastDooPalette.Muted, fontSize = 14.sp, lineHeight = 21.sp, textAlign = TextAlign.Center
                )
                Surface(color = Color.White, shape = RoundedCornerShape(13.dp), border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule)) {
                    Text(email, Modifier.padding(horizontal = 15.dp, vertical = 11.dp), color = CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                Text(if (verification) "CHECK EVERY MAIL FOLDER" else "CAN’T FIND THE RESET EMAIL?", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (verification) "Email apps sort new messages into different folders. Please check each one:"
                    else "Your email app may have filtered the message. Check each folder below:",
                    color = CastDooPalette.Muted, fontSize = 13.sp, lineHeight = 19.sp
                )
                val folders = listOf(
                    "Inbox" to "Start here and refresh your mailbox.",
                    "Spam / Junk" to "Important: check this folder carefully.",
                    "Promotions" to "Automated messages may be sorted here.",
                    "Social" to "Check social and community categories.",
                    "Updates" to "Look in updates and notifications.",
                    "All Mail" to "Search all received and archived messages.",
                    "Trash" to "Make sure the message was not deleted."
                )
                folders.forEachIndexed { i, folder ->
                    val priority = i == 1
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp))
                            .background(if (priority) Color(0xFFFFF2F0) else Color.White)
                            .border(1.dp, if (priority) Color(0xFFFFC9C2) else CastDooPalette.Rule, RoundedCornerShape(13.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)
                    ) {
                        Box(Modifier.size(32.dp).clip(CircleShape).background(if (priority) Color(0xFFFFDDD7) else CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
                            Text(if (priority) "!" else (i + 1).toString(), color = if (priority) Color(0xFFB9382B) else CastDooPalette.Accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(folder.first, color = if (priority) Color(0xFF9F3027) else CastDooPalette.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(folder.second, color = CastDooPalette.Muted, fontSize = 12.sp, lineHeight = 17.sp)
                        }
                        if (priority) Text("CHECK", color = Color(0xFFB9382B), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Surface(color = CastDooPalette.BlueTint, shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Still missing?", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("Search your mailbox for “CastDoo”. Also check blocked senders and email filters. Wait a minute, then refresh your folders.", color = CastDooPalette.Muted, fontSize = 12.sp, lineHeight = 18.sp)
                    }
                }
            }
            if (status.isNotBlank()) {
                Surface(color = CastDooPalette.SurfaceRaised, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(status, Modifier.padding(12.dp), color = CastDooPalette.Text, fontSize = 12.sp, lineHeight = 18.sp)
                }
            }
            Button(onClick = onResend, enabled = !isSending, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = CastDooPalette.Accent)) {
                if (isSending) CircularProgressIndicator(Modifier.size(19.dp), color = Color.White, strokeWidth = 2.dp)
                else Text(if (verification) "Resend verification email" else "Resend reset email", color = Color.White, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                Text("Back to login", color = CastDooPalette.Accent, fontWeight = FontWeight.SemiBold)
            }
            Text(
                if (verification) "Once verified, return to CastDoo and sign in with this email."
                else "Open the reset link, choose a new password, then return to CastDoo to sign in.",
                Modifier.fillMaxWidth(), color = CastDooPalette.Muted, fontSize = 11.sp, lineHeight = 16.sp, textAlign = TextAlign.Center
            )
        }
    }
}
