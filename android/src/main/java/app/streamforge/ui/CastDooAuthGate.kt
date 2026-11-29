package app.streamforge.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val auth = remember { FirebaseAuth.getInstance() }
    val db = remember { FirebaseFirestore.getInstance() }
    var checking by remember { mutableStateOf(true) }
    var authenticated by remember { mutableStateOf(false) }
    var supabaseSession by remember { mutableStateOf(CastDooSupabaseAuth.load(context)) }
    var isSupabaseAccount by remember { mutableStateOf(false) }
    var loginIdentifier by remember { mutableStateOf("") }
    var signupUsername by remember { mutableStateOf("") }
    var authMode by remember { mutableStateOf("login") }
    var loginPassword by remember { mutableStateOf("") }
    var acceptedTerms by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf("") }
    var legalPage by remember { mutableStateOf("") }

    LaunchedEffect(authenticated) {
        if (authenticated && !isSupabaseAccount) {
            CastDooPushRegistration.register(context)
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    DisposableEffect(auth) {
        CastDooSupabaseAuth.onSessionCleared = {
            supabaseSession = null
            isSupabaseAccount = false
            authenticated = false
            checking = false
        }
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            val user = firebaseAuth.currentUser
            if (user == null) {
                val savedSession = CastDooSupabaseAuth.load(context)
                if (savedSession == null) {
                    supabaseSession = null
                    isSupabaseAccount = false
                    authenticated = false
                    checking = false
                } else {
                    checking = true
                    Thread {
                        val refreshed = runCatching { CastDooSupabaseAuth.refresh(savedSession) }.getOrNull()
                        android.os.Handler(context.mainLooper).post {
                            if (refreshed != null) {
                                CastDooSupabaseAuth.save(context, refreshed)
                                supabaseSession = refreshed
                                isSupabaseAccount = true
                                authenticated = true
                            } else {
                                CastDooSupabaseAuth.clear(context)
                                supabaseSession = null
                                isSupabaseAccount = false
                                authenticated = false
                            }
                            checking = false
                        }
                    }.start()
                }
            } else {
                isSupabaseAccount = false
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
        onDispose {
            auth.removeAuthStateListener(listener)
            CastDooSupabaseAuth.onSessionCleared = null
        }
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
                                        isSupabaseAccount = false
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
        CastDooBackdrop(base = CastDooPalette.LightBackground) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    CastDooWordmark(fontSize = 42.sp, animated = true)
                    CircularProgressIndicator(color = CastDooPalette.Accent)
                    Text("Preparing your studio…", color = CastDooPalette.Muted, fontSize = 13.sp)
                }
            }
        }
    } else if (authenticated) {
        content()
    } else {
        CastDooBackdrop(base = CastDooPalette.LightBackground) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.fillMaxWidth().widthIn(max = 440.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    CastDooWordmark(fontSize = 42.sp, animated = true)
                    Text("Welcome", color = CastDooPalette.Text, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Sign in to access your streaming studio, save your account and connect with your community.",
                    color = CastDooPalette.Muted, fontSize = 14.sp, lineHeight = 21.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth().background(CastDooPalette.Surface, RoundedCornerShape(14.dp))
                        .clickable { acceptedTerms = !acceptedTerms }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = acceptedTerms,
                        onCheckedChange = { acceptedTerms = it },
                        colors = CheckboxDefaults.colors(checkedColor = CastDooPalette.Accent)
                    )
                    Column(Modifier.weight(1f)) {
                        Text("I agree to the", color = CastDooPalette.Text, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                "Terms & Conditions",
                                color = CastDooPalette.Accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable {
                                    legalPage = "terms"
                                }
                            )
                            Text("and", color = CastDooPalette.Muted, fontSize = 13.sp)
                            Text(
                                "Privacy Policy",
                                color = CastDooPalette.Accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable {
                                    legalPage = "privacy"
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = loginIdentifier,
                    onValueChange = { loginIdentifier = it.take(254) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(if (authMode == "signup") "Email address" else "Email or username") },
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp)
                )
                if (authMode == "signup") {
                    OutlinedTextField(
                        value = signupUsername,
                        onValueChange = { signupUsername = it.filter { ch -> ch.isLetterOrDigit() || ch == '_' || ch == '.' }.take(24) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Username (3–24 characters)") },
                        enabled = !busy,
                        shape = RoundedCornerShape(14.dp)
                    )
                }
                OutlinedTextField(
                    value = loginPassword,
                    onValueChange = { loginPassword = it.take(128) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp)
                )
                Button(
                    onClick = {
                        if (!acceptedTerms) {
                            errorText = "Accept the Terms & Conditions to continue."
                        } else if (loginIdentifier.isBlank() || loginPassword.isBlank() || (authMode == "signup" && signupUsername.length < 3)) {
                            errorText = if (authMode == "signup") "Enter a valid email, username and password." else "Enter your email/username and password."
                        } else {
                            busy = true
                            errorText = if (authMode == "signup") "Creating your account…" else ""
                            Thread {
                                val result = runCatching {
                                    if (authMode == "signup") CastDooSupabaseAuth.signup(context, loginIdentifier, signupUsername, loginPassword)
                                    else CastDooSupabaseAuth.login(loginIdentifier, loginPassword)
                                }
                                android.os.Handler(context.mainLooper).post {
                                    result.onSuccess { session ->
                                        CastDooSupabaseAuth.save(context, session)
                                        supabaseSession = session
                                        isSupabaseAccount = true
                                        authenticated = true
                                        errorText = ""
                                    }.onFailure { error ->
                                        errorText = error.message ?: "Email sign-in failed."
                                    }
                                    busy = false
                                }
                            }.start()
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CastDooPalette.Surface, contentColor = CastDooPalette.Accent)
                ) {
                    Text(if (authMode == "signup") "Create account" else "Continue with email", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                TextButton(
                    enabled = !busy,
                    onClick = {
                        authMode = if (authMode == "login") "signup" else "login"
                        errorText = ""
                        loginPassword = ""
                    }
                ) {
                    Text(if (authMode == "login") "New to CastDoo? Create account" else "Already have an account? Sign in", color = CastDooPalette.Accent)
                }
                Text(
                    "Signup uses a device-bound security challenge and rate limits. Email verification is disabled.",
                    color = CastDooPalette.Muted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
                Button(
                    onClick = {
                        if (activity == null) {
                            errorText = "Unable to open Google sign-in from this screen."
                        } else if (!acceptedTerms) {
                            errorText = "Accept the Terms & Conditions to continue."
                        } else {
                            busy = true
                            errorText = ""
                            val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                                .requestEmail()
                                .requestIdToken(CASTDOO_WEB_CLIENT_ID)
                                .build()
                            googleLauncher.launch(GoogleSignIn.getClient(activity, options).signInIntent)
                        }
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CastDooPalette.Accent, contentColor = CastDooPalette.LightSurface)
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(21.dp), strokeWidth = 2.dp, color = CastDooPalette.Ink)
                    else Text("Continue with Google", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                if (errorText.isNotBlank()) {
                    Text(errorText, color = CastDooPalette.Danger, fontSize = 12.sp)
                }
                Text("Secure sign-in powered by Google", color = CastDooPalette.Muted, fontSize = 11.sp)
                }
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
            repeat(6) { append(alphabet[Random.nextInt(alphabet.length)]) }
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

CastDoo processes your Google account ID, name, email and profile photo for Google sign-in, or your email, username and Supabase account ID for email/password sign-in. Depending on features used, it may also process your provider-specific CastDoo ID, friends and invitations, settings, notification device tokens, streaming sessions and technical diagnostics.

We use this information to authenticate you, provide requested features, deliver notifications, prevent abuse, maintain security and improve reliability. Google/Firebase and Supabase provide separate authentication and selected app data services. Supabase stores cross-provider social profiles and related social records. MongoDB Atlas stores service records and notification device registrations. Firebase Cloud Messaging and UnifiedPush may be used to deliver notifications.

We do not intend to sell personal information. Data may be processed by infrastructure providers or disclosed when legally required. Records are retained as needed to operate the service, meet legal obligations and protect security. Contact the support channel inside the app for account requests.

No online service can guarantee absolute security. This notice should be reviewed against the final operating entity, local laws, retention practices and actual service configuration before public release.
"""

private const val AUTH_TERMS_TEXT = """CASTDOO TERMS AND CONDITIONS

By creating or using a CastDoo account, you agree to use the service lawfully and respectfully.

1. Keep your Google or email/password account secure and provide accurate profile information.
2. Do not use CastDoo to break laws, infringe rights, harass people, distribute harmful content or disrupt the service.
3. You are responsible for content you stream, record, upload, share or send and must have the rights and permissions needed to use it.
4. Features may change or be interrupted. Unlimited storage, bandwidth or uninterrupted service is not guaranteed.
5. Sign-in may rely on Google/Firebase or Supabase depending on the account provider. Their terms may also apply.
6. Access may be restricted when reasonably necessary to protect users, the service or comply with law.
7. Account deletion and subscription cancellation controls will be provided in app before paid subscriptions are enabled.
8. These terms may be updated as the service changes.

This is a prototype service notice, not legal advice. Review it for the final operating entity and applicable jurisdictions.
"""
