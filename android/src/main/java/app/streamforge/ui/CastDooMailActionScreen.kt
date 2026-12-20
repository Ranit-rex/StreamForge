package app.streamforge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
    val blue = Color(0xFF1763C6)
    val paleBlue = Color(0xFFEAF3FF)
    val ink = Color(0xFF17243A)
    val muted = Color(0xFF66758A)

    Box(
        Modifier.fillMaxSize().background(Color(0xFFF3F7FD)).padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().widthIn(max = 390.dp),
            color = Color.White,
            shape = RoundedCornerShape(26.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFDCE8F7)),
            shadowElevation = 8.dp
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CastDooWordmark(fontSize = 24.sp, animated = false)
                Box(Modifier.size(54.dp).clip(CircleShape).background(paleBlue), contentAlignment = Alignment.Center) {
                    Text(if (verification) "✉" else "↻", color = blue, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    if (verification) "Verify your email" else "Reset your password",
                    color = ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
                )
                Text(
                    if (verification) "We sent a link to activate your CastDoo account."
                    else "We sent a secure link to create a new password.",
                    color = muted, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center
                )
                Surface(Modifier.fillMaxWidth(), color = paleBlue, shape = RoundedCornerShape(12.dp)) {
                    Text(
                        email, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center, maxLines = 1
                    )
                }
                Text(
                    "Check your Inbox and Spam / Junk folder for the CastDoo email.",
                    color = muted, fontSize = 12.sp, lineHeight = 17.sp, textAlign = TextAlign.Center
                )
                if (status.isNotBlank()) {
                    Text(
                        status, Modifier.fillMaxWidth(),
                        color = if (status.contains("could not", true) || status.contains("failed", true)) Color(0xFFB42318) else blue,
                        fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center
                    )
                }
                Button(
                    onClick = onResend, enabled = !isSending,
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = blue)
                ) {
                    if (isSending) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                    else Text(if (verification) "Resend verification email" else "Resend reset email", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
                TextButton(onClick = onBack, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp)) {
                    Text("Back to sign in", color = blue, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }
    }
}
