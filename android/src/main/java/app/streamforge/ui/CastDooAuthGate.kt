package app.streamforge.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlin.random.Random
import app.streamforge.notifications.CastDooPushRegistration

private const val CASTDOO_WEB_CLIENT_ID =
    "464964505379-adhjuamik8b98s9fhmg0ggpmbm6q12d9.apps.googleusercontent.com"
private const val CASTDOO_TERMS_VERSION = "1.0"

@Composable
fun CastDooAuthGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val haptics = LocalHapticFeedback.current
    val view = LocalView.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val auth = remember { FirebaseAuth.getInstance() }
    val db = remember { FirebaseFirestore.getInstance() }
    var checking by remember { mutableStateOf(true) }
    var authenticated by remember { mutableStateOf(false) }
    var acceptedTerms by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf("") }
    var legalPage by remember { mutableStateOf("") }

    LaunchedEffect(authenticated) {
        if (authenticated) {
            CastDooPushRegistration.register(context)
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            val user = firebaseAuth.currentUser
            if (user == null) {
                authenticated = false
                checking = false
            } else {
                checking = true
                db.collection("users").document(user.uid).get()
                    .addOnSuccessListener { snapshot ->
                        authenticated = snapshot.exists()
                        checking = false
                    }
                    .addOnFailureListener { error ->
                        authenticated = false
                        checking = false
                        errorText = "Could not verify your account. Check your internet and try again."
                    }
            }
        }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }

    val googleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        try {
            val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
            val account = task.getResult(ApiException::class.java)
                val idToken = account.idToken
                if (idToken.isNullOrBlank()) {
                    busy = false
                    errorText = "Google did not return an ID token. Verify the Web OAuth client in Firebase."
                } else {
                    val credential = GoogleAuthProvider.getCredential(idToken, null)
                    auth.signInWithCredential(credential)
                        .addOnSuccessListener { resultAuth ->
                            val user = resultAuth.user
                            if (user == null) {
                                busy = false
                                errorText = "Google account could not be loaded."
                            } else if (!acceptedTerms) {
                                busy = false
                                errorText = "Please accept the Terms & Conditions first."
                                auth.signOut()
                            } else {
                                createCastDooProfile(db, user) { success, message ->
                                    busy = false
                                    if (success) {
                                        authenticated = true
                                        errorText = ""
                                    } else {
                                        errorText = message
                                    }
                                }
                            }
                        }
                        .addOnFailureListener { error ->
                            busy = false
                            errorText = error.localizedMessage ?: "Google authentication failed."
                        }
                }
        } catch (error: ApiException) {
            busy = false
            errorText = when (error.statusCode) {
                10 -> "Google sign-in configuration error (code 10). The installed APK signing SHA-1 must match Firebase."
                12501 -> "Google sign-in was cancelled."
                else -> "Google sign-in failed (code ${error.statusCode})."
            }
        } catch (error: Exception) {
            busy = false
            errorText = error.localizedMessage ?: "Google sign-in failed."
        }
    }

    if (legalPage.isNotBlank()) {
        val privacy = legalPage == "privacy"
        AlertDialog(
            onDismissRequest = { legalPage = "" },
            title = { Text(if (privacy) "Privacy policy" else "Terms & conditions") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(if (privacy) AUTH_PRIVACY_TEXT else AUTH_TERMS_TEXT, fontSize = 12.sp, lineHeight = 18.sp)
                }
            },
            confirmButton = { TextButton(onClick = { legalPage = "" }) { Text("Close") } }
        )
    }

    if (checking) {
        Box(
            Modifier.fillMaxSize().background(CastDooPalette.LightBackground),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                CastDooWordmark()
                CircularProgressIndicator(color = CastDooPalette.Accent)
                Text("Preparing your studio…", color = CastDooPalette.Muted, fontSize = 13.sp)
            }
        }
    } else if (authenticated) {
        content()
    } else {
        val cardScale by animateFloatAsState(if (busy) 0.985f else 1f, animationSpec = tween(220), label = "login-card-scale")
        var introVisible by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { introVisible = true }
        Box(
            Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFFE2E5ED), Color(0xFFF0DFE9), Color(0xFFDCE8F6)))).padding(horizontal = 22.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp).graphicsLayer { scaleX = cardScale; scaleY = cardScale }
                    .background(Color(0xFFEEF0F5), RoundedCornerShape(30.dp))
                    .border(1.dp, Color(0xFFDADCE5), RoundedCornerShape(30.dp)).padding(horizontal = 22.dp, vertical = 26.dp),
                horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(17.dp)
            ) {
                AnimatedVisibility(visible = introVisible, enter = fadeIn(tween(450)) + slideInVertically(tween(450)) { it / 4 }) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CastDooWordmark()
                        Text("Your stream. Your space.", color = CastDooPalette.Text, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
                        Text("A calmer place to create, go live and bring your community together.", color = CastDooPalette.Muted, fontSize = 14.sp, lineHeight = 21.sp)
                        Row(Modifier.fillMaxWidth().background(Color(0xFFECEAF4), RoundedCornerShape(18.dp)).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(42.dp).background(Color(0xFFE0DAF3), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                                Text("↗", color = CastDooPalette.Accent, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("Studio access", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text("Scenes, live tools and recordings in one place", color = CastDooPalette.Muted, fontSize = 11.sp, lineHeight = 15.sp)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().background(Color(0xFFEDECF1), RoundedCornerShape(17.dp))
                    .clickable { acceptedTerms = !acceptedTerms; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); view.playSoundEffect(android.view.SoundEffectConstants.CLICK) }
                    .padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = acceptedTerms, onCheckedChange = { acceptedTerms = it; haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        colors = CheckboxDefaults.colors(checkedColor = CastDooPalette.Accent))
                    Column(Modifier.weight(1f)) {
                        Text("I agree to the", color = CastDooPalette.Text, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("Terms & Conditions", color = CastDooPalette.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { legalPage = "terms" })
                            Text("and", color = CastDooPalette.Muted, fontSize = 12.sp)
                            Text("Privacy Policy", color = CastDooPalette.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { legalPage = "privacy" })
                        }
                    }
                }
                Button(onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    view.playSoundEffect(android.view.SoundEffectConstants.CLICK)
                    if (activity == null) errorText = "Unable to open Google sign-in from this screen."
                    else if (!acceptedTerms) errorText = "Accept the Terms & Conditions to continue."
                    else {
                        busy = true; errorText = ""
                        val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).requestEmail().requestIdToken(CASTDOO_WEB_CLIENT_ID).build()
                        googleLauncher.launch(GoogleSignIn.getClient(activity, options).signInIntent)
                    }
                }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(17.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CastDooPalette.Accent, contentColor = Color.White)) {
                    if (busy) CircularProgressIndicator(Modifier.size(21.dp), strokeWidth = 2.dp, color = Color.White)
                    else Text("Continue with Google", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                AnimatedVisibility(errorText.isNotBlank(), enter = fadeIn() + slideInVertically()) {
                    Text(errorText, color = CastDooPalette.Danger, fontSize = 12.sp, lineHeight = 17.sp)
                }
                Text("Secure sign-in powered by Google", color = CastDooPalette.Muted, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
    }
}

private fun createCastDooProfile(
    db: FirebaseFirestore,
    user: FirebaseUser,
    onComplete: (Boolean, String) -> Unit
) {
    val userRef = db.collection("users").document(user.uid)
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
    db.runTransaction { transaction ->
        val existing = transaction.get(userRef)
        if (existing.exists()) {
            return@runTransaction true
        }
        val publicId = buildString {
            repeat(5) { append(alphabet[Random.nextInt(alphabet.length)]) }
        }
        val publicIdRef = db.collection("publicIds").document(publicId)
        val claimed = transaction.get(publicIdRef)
        if (claimed.exists()) {
            throw IllegalStateException("A user ID collision occurred. Please try signing in again.")
        }
        val now = FieldValue.serverTimestamp()
        val profile = hashMapOf<String, Any?>(
            "uid" to user.uid,
            "publicId" to publicId,
            "displayName" to (user.displayName?.take(60) ?: "CastDoo User"),
            "email" to user.email,
            "photoUrl" to user.photoUrl?.toString(),
            "createdAt" to now,
            "updatedAt" to now,
            "termsAcceptedAt" to FieldValue.serverTimestamp(),
            "termsVersion" to CASTDOO_TERMS_VERSION,
            "provider" to "google.com",
            "accountStatus" to "active"
        )
        transaction.set(publicIdRef, mapOf("uid" to user.uid, "createdAt" to FieldValue.serverTimestamp()))
        transaction.set(userRef, profile, SetOptions.merge())
        true
    }.addOnSuccessListener {
        onComplete(true, "")
    }.addOnFailureListener { error ->
        onComplete(false, error.localizedMessage ?: "Could not create your CastDoo profile.")
    }
}


private const val AUTH_PRIVACY_TEXT = """CASTDOO PRIVACY POLICY

CastDoo processes your Google account ID, name, email and profile photo to create and secure your account. Depending on features used, it may also process your CastDoo ID, friends and invitations, settings, notification device tokens, streaming sessions and technical diagnostics.

We use this information to authenticate you, provide requested features, deliver notifications, prevent abuse, maintain security and improve reliability. Google and Firebase provide authentication and selected app data services. MongoDB Atlas stores service records and notification device registrations. Firebase Cloud Messaging and UnifiedPush may be used to deliver notifications.

We do not intend to sell personal information. Data may be processed by infrastructure providers or disclosed when legally required. Records are retained as needed to operate the service, meet legal obligations and protect security. Contact the support channel inside the app for account requests.

No online service can guarantee absolute security. This notice should be reviewed against the final operating entity, local laws, retention practices and actual service configuration before public release.
"""

private const val AUTH_TERMS_TEXT = """CASTDOO TERMS AND CONDITIONS

By creating or using a CastDoo account, you agree to use the service lawfully and respectfully.

1. Keep your Google account secure and provide accurate profile information.
2. Do not use CastDoo to break laws, infringe rights, harass people, distribute harmful content or disrupt the service.
3. You are responsible for content you stream, record, upload, share or send and must have the rights and permissions needed to use it.
4. Features may change or be interrupted. Unlimited storage, bandwidth or uninterrupted service is not guaranteed.
5. Sign in and some features rely on Google, Firebase and other providers whose terms may also apply.
6. Access may be restricted when reasonably necessary to protect users, the service or comply with law.
7. Account deletion and subscription cancellation controls will be provided in app before paid subscriptions are enabled.
8. These terms may be updated as the service changes.

This is a prototype service notice, not legal advice. Review it for the final operating entity and applicable jurisdictions.
"""


@Composable
private fun CastDooWordmark() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        Text("Cast", color = CastDooPalette.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)
        Text("Doo", color = CastDooPalette.Accent, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp)
        Box(Modifier.padding(start = 7.dp).size(7.dp).background(CastDooPalette.AccentAlt, RoundedCornerShape(50)))
    }
}
