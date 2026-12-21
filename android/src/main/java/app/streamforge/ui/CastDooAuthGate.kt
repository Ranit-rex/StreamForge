package app.streamforge.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.auth.FirebaseAuth
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.logInWith
import com.revenuecat.purchases.logOutWith
import app.streamforge.notifications.CastDooPushRegistration
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

private const val CASTDOO_WEB_CLIENT_ID =
    "464964505379-adhjuamik8b98s9fhmg0ggpmbm6q12d9.apps.googleusercontent.com"
private const val CASTDOO_TERMS_VERSION = "1.0"
private const val CASTDOO_PRIVACY_URL = "https://playovia.xyz/castdoo-privacy.html"
private const val CASTDOO_TERMS_URL = "https://playovia.xyz/castdoo-terms.html"
private const val SUPABASE_URL = "https://gpqvxqtqqsqfheecermk.supabase.co"
private const val SUPABASE_FUNCTION = "$SUPABASE_URL/functions/v1/castdoo-social"
private const val SUPABASE_PUBLISHABLE_KEY = "sb_publishable_E0oh5JkKpt69FrB4_1V_AQ_9uXgOgVr"
private val authHttp = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .build()
private val jsonMedia = "application/json; charset=utf-8".toMediaType()

@Composable
fun CastDooAuthGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    val auth = remember { FirebaseAuth.getInstance() }
    val db = remember { FirebaseFirestore.getInstance() }
    val systemDarkTheme = androidx.compose.foundation.isSystemInDarkTheme()
    remember(context) {
        val prefs = context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("firebase_auth_cutover_v1", false)) {
            clearCastDooSupabaseSession(context)
            prefs.edit().putBoolean("firebase_auth_cutover_v1", true).apply()
        }
        val themePrefs = context.getSharedPreferences("streamforge_studio", Context.MODE_PRIVATE)
        val themeMode = resolveCastDooThemePreference(context, systemDarkTheme)
        CastDooPalette.applyTheme(themeMode)
        val savedAccent = themePrefs.getString("ui_accent", null)
        val accent = if (savedAccent.isNullOrBlank() || savedAccent.equals("#8065D8", true) || savedAccent.equals("#246FE5", true)) "#1763C6" else savedAccent
        CastDooPalette.Accent = runCatching { Color(android.graphics.Color.parseColor(accent)) }.getOrDefault(Color(0xFF1763C6))
        true
    }
    var checking by remember { mutableStateOf(true) }
    var authenticated by remember { mutableStateOf(false) }
    var acceptedTerms by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf("") }
    var showVerificationPage by remember { mutableStateOf(false) }
    var showResetPage by remember { mutableStateOf(false) }
    var authMailAddress by remember { mutableStateOf("") }
    var authMailStatus by remember { mutableStateOf("") }

    fun openLegalPage(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { errorText = "Could not open the legal page. Please try again." }
    }
    var authMode by remember { mutableStateOf("login") }
    var showEmailForm by remember { mutableStateOf(false) }
    var identifier by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var shakeTick by remember { mutableIntStateOf(0) }
    var interacted by remember { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(shakeTick) {
        if (shakeTick > 0) {
            repeat(3) {
                shake.animateTo(10f, tween(45))
                shake.animateTo(-10f, tween(45))
            }
            shake.animateTo(0f, tween(45))
        }
    }
    LaunchedEffect(authenticated) {
        if (authenticated && interacted) CastDooFeedback.perform(context, CastDooCue.Success)
    }

    DisposableEffect(auth) {
        val authStatePrefs = context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
        val signOutListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "signed_out_at" && auth.currentUser == null) {
                authenticated = false
                checking = false
            }
        }
        authStatePrefs.registerOnSharedPreferenceChangeListener(signOutListener)
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            val user = firebaseAuth.currentUser
            val provider = authStatePrefs.getString("active_provider", "").orEmpty()
            if (user == null) {
                // Clear RevenueCat's identified session only after a real CastDoo sign-out.
                val previousRevenueCatUser = authStatePrefs.getString("revenuecat_app_user_id", null)
                if (!previousRevenueCatUser.isNullOrBlank()) {
                    Purchases.sharedInstance.logOutWith(
                        onError = { error ->
                            android.util.Log.w("CastDooRevenueCat", "RevenueCat logout failed; it will retry on next auth-state change: ${error.message}")
                        },
                        onSuccess = {
                            authStatePrefs.edit().remove("revenuecat_app_user_id").apply()
                        }
                    )
                }
                // Firebase is the only sign-in provider in this app version.
                // Clear any cached legacy Supabase session instead of restoring it.
                if (provider == "supabase") clearCastDooSupabaseSession(context)
                authenticated = false
                checking = false
            } else {
                // Email/password users must verify once at first sign-in. Google
                // identities are already verified by Google's authentication flow.
                val isGoogleIdentity = user.providerData.any { it.providerId == "google.com" }
                if (!isGoogleIdentity && !user.isEmailVerified) {
                    authenticated = false
                    checking = false
                } else {
                    if (provider != "google") setCastDooAuthProvider(context, "google")
                    checking = true
                    db.collection("users").document(user.uid).get()
                        .addOnSuccessListener { snapshot ->
                            authenticated = snapshot.exists()
                            checking = false
                        }
                        .addOnFailureListener {
                            authenticated = false
                            checking = false
                            errorText = "Could not verify your Firebase account. Check your internet and try again."
                        }
                }
            }
        }
        auth.addAuthStateListener(listener)
        onDispose {
            auth.removeAuthStateListener(listener)
            authStatePrefs.unregisterOnSharedPreferenceChangeListener(signOutListener)
        }
    }

    LaunchedEffect(authenticated, auth.currentUser?.uid) {
        if (authenticated) {
            val firebaseUid = auth.currentUser?.uid
            if (!firebaseUid.isNullOrBlank()) {
                if (Purchases.sharedInstance.appUserID == firebaseUid) {
                    context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
                        .edit().putString("revenuecat_app_user_id", firebaseUid).apply()
                } else {
                    Purchases.sharedInstance.logInWith(
                        firebaseUid,
                        onError = { error ->
                            android.util.Log.w("CastDooRevenueCat", "RevenueCat identity login failed: ${error.message}")
                        },
                        onSuccess = { _, _ ->
                            context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
                                .edit().putString("revenuecat_app_user_id", firebaseUid).apply()
                        }
                    )
                }
            }
            CastDooPushRegistration.register(context)
            // Publish the device-held E2EE public key as soon as the account is authenticated.
            // Retry transient network/session failures so friends can add this user to groups
            // without requiring them to open the Chat tab manually.
            var identityReady = false
            repeat(4) { attempt ->
                if (!identityReady) {
                    val profileId = runCatching { CastDooChatNetwork.registerIdentity(context) }
                        .onFailure { android.util.Log.w("CastDooChat", "Secure chat identity registration attempt ${attempt + 1} failed", it) }
                        .getOrNull()
                    if (!profileId.isNullOrBlank()) {
                        CastDooChatBridge.myProfileId = profileId
                        identityReady = true
                    } else if (attempt < 3) {
                        delay(2000)
                    }
                }
            }
            if (!identityReady) android.util.Log.w("CastDooChat", "Secure chat identity is not registered yet; it will retry when the app session is refreshed")
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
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
                errorText = "Google did not return an ID token. Please try again."
            } else {
                clearCastDooSupabaseSession(context)
                setCastDooAuthProvider(context, "google")
                val credential = GoogleAuthProvider.getCredential(idToken, null)
                auth.signInWithCredential(credential)
                    .addOnSuccessListener { resultAuth ->
                        val user = resultAuth.user
                        if (user == null) {
                            busy = false
                            errorText = "Google account could not be loaded."
                        } else {
                            createCastDooProfile(db, user) { success, message ->
                                busy = false
                                if (success) {
                                    authenticated = true
                                    errorText = ""
                                } else errorText = message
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
                10 -> "Google sign-in configuration error. Please contact support."
                12501 -> "Google sign-in was cancelled."
                else -> "Google sign-in failed. Please try again."
            }
        } catch (error: Exception) {
            busy = false
            errorText = error.localizedMessage ?: "Google sign-in failed."
        }
    }

    if (showVerificationPage) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { showVerificationPage = false }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            CastDooMailActionScreen(
                kind = "verify", email = authMailAddress, isSending = busy, status = authMailStatus,
                onResend = {
                    val resendUser = FirebaseAuth.getInstance().currentUser?.takeIf { it.email.equals(authMailAddress, true) }
                    if (resendUser == null) authMailStatus = "Return to login and sign in with this email to request another verification link."
                    else {
                        busy = true
                        resendUser.sendEmailVerification().addOnCompleteListener { task ->
                            busy = false
                            authMailStatus = if (task.isSuccessful) "A fresh verification email has been sent." else (task.exception?.localizedMessage ?: "Could not resend the email.")
                        }
                    }
                },
                onBack = { auth.signOut(); setCastDooAuthProvider(context, ""); showVerificationPage = false; showEmailForm = true; authMode = "login"; identifier = authMailAddress; password = ""; errorText = "Verify your email, then sign in here." }
            )
        }
    } else if (showResetPage) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { showResetPage = false }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            CastDooMailActionScreen(
                kind = "reset", email = authMailAddress, isSending = busy, status = authMailStatus,
                onResend = {
                    busy = true
                    auth.sendPasswordResetEmail(authMailAddress).addOnCompleteListener { task ->
                        busy = false
                        authMailStatus = if (task.isSuccessful) "A fresh password reset email has been sent." else (task.exception?.localizedMessage ?: "Could not resend the email.")
                    }
                },
                onBack = { showResetPage = false; showEmailForm = true; authMode = "login"; identifier = authMailAddress; password = "" }
            )
        }
    } else if (checking) {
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
            Box(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().widthIn(max = 440.dp),
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    CastDooWordmark(fontSize = 38.sp, animated = true)
                    if (showEmailForm) {
                        Text(
                            if (authMode == "signup") "Create your account" else "Sign in with email",
                            color = CastDooPalette.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (authMode == "signup")
                                "Set up your CastDoo account to save your studio and connect with friends."
                            else
                                "Use your Firebase email and password to continue.",
                            color = CastDooPalette.Muted, fontSize = 14.sp, lineHeight = 21.sp
                        )
                    }

                    if (showEmailForm) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                showEmailForm = false
                                authMode = "login"
                                acceptedTerms = false
                                errorText = ""
                            },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("‹", color = CastDooPalette.Accent, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
                            Text("Back to sign in", color = CastDooPalette.Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }

                        Row(
                            Modifier.fillMaxWidth().background(CastDooPalette.Surface, RoundedCornerShape(14.dp)).padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            AuthChoice("Sign in", authMode == "login", Modifier.weight(1f)) {
                                authMode = "login"; acceptedTerms = false; errorText = ""
                            }
                            AuthChoice("Create account", authMode == "signup", Modifier.weight(1f)) {
                                authMode = "signup"; acceptedTerms = false; errorText = ""
                            }
                        }

                        if (authMode == "signup") {
                            AuthField("Your name", displayName, { displayName = it.take(60) }, "Name shown on your profile")
                            AuthField("Username", username, { username = it.take(24) }, "Choose a unique username")
                            AuthField("Email", email, { email = it.trim().take(254) }, "Your email address", KeyboardType.Email)
                        } else {
                            AuthField("Email", identifier, { identifier = it.trim().take(254) }, "Enter your email address", KeyboardType.Email)
                        }

                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Password") },
                            placeholder = { Text("Enter password") },
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                TextButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Text(if (passwordVisible) "Hide" else "Show", color = CastDooPalette.Accent)
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = CastDooPalette.Accent,
                                unfocusedBorderColor = CastDooPalette.Muted,
                                focusedLabelColor = CastDooPalette.Accent
                            )
                        )
                        if (authMode == "signup") {
                            PasswordRules(password)
                            Row(
                                Modifier.fillMaxWidth().graphicsLayer { translationX = shake.value }.padding(horizontal = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = acceptedTerms,
                                    onCheckedChange = { acceptedTerms = it },
                                    modifier = Modifier.size(28.dp),
                                    colors = CheckboxDefaults.colors(checkedColor = CastDooPalette.Accent)
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("I agree to the ", color = CastDooPalette.Muted, fontSize = 11.sp)
                                        Text("Terms & Conditions", color = CastDooPalette.Accent, fontSize = 11.sp,
                                            modifier = Modifier.clickable { openLegalPage(CASTDOO_TERMS_URL) })
                                    }
                                    Text("and have read the Privacy Policy", color = CastDooPalette.Muted, fontSize = 11.sp,
                                        modifier = Modifier.clickable { openLegalPage(CASTDOO_PRIVACY_URL) })
                                }
                            }
                        }

                    Button(
                        onClick = {
                            val isSignup = authMode == "signup"
                            val cleanEmail = (if (isSignup) email else identifier).trim().lowercase()
                            val cleanUsername = username.trim()
                            if (isSignup && !acceptedTerms) {
                                shakeTick++
                                CastDooFeedback.perform(context, CastDooCue.Warning)
                                errorText = "Please accept the Terms & Conditions and Privacy Policy to create your account."
                            } else if (!android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
                                errorText = "Enter a valid email address."
                            } else if (isSignup && !cleanUsername.matches(Regex("^[A-Za-z0-9_.]{3,24}$"))) {
                                errorText = "Username must be 3–24 letters, numbers, dots or underscores."
                            } else if (isSignup && !passwordIsValid(password)) {
                                errorText = "Password must have at least 8 characters, an uppercase letter, a lowercase letter and a number."
                            } else {
                                interacted = true
                                CastDooFeedback.perform(context, CastDooCue.Select)
                                busy = true
                                errorText = ""
                                if (isSignup) {
                                    val cleanName = displayName.trim().ifBlank { cleanUsername }.take(60)
                                    auth.createUserWithEmailAndPassword(cleanEmail, password)
                                        .addOnSuccessListener { authResult ->
                                            val newUser = authResult.user
                                            if (newUser == null) {
                                                busy = false
                                                errorText = "Firebase could not create your account. Please try again."
                                            } else {
                                                newUser.updateProfile(
                                                    com.google.firebase.auth.UserProfileChangeRequest.Builder()
                                                        .setDisplayName(cleanName)
                                                        .build()
                                                ).addOnCompleteListener {
                                                    createCastDooProfile(
                                                        db, newUser, providerId = "password",
                                                        username = cleanUsername, displayName = cleanName
                                                    ) { success, message ->
                                                        if (success) {
                                                            authMailAddress = cleanEmail
                                                            authMailStatus = ""
                                                            newUser.sendEmailVerification()
                                                                .addOnSuccessListener {
                                                                    busy = false
                                                                    authenticated = false
                                                                    checking = false
                                                                    showVerificationPage = true
                                                                }
                                                                .addOnFailureListener { verifyError ->
                                                                    busy = false
                                                                    authenticated = false
                                                                    checking = false
                                                                    authMailStatus = "We could not send the verification email: ${verifyError.localizedMessage ?: "Please try again."}"
                                                                    showVerificationPage = true
                                                                }
                                                        } else {
                                                            newUser.delete().addOnCompleteListener {
                                                                auth.signOut()
                                                                setCastDooAuthProvider(context, "")
                                                                busy = false
                                                                errorText = message.ifBlank { "Could not finish creating your CastDoo profile." }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        .addOnFailureListener { error ->
                                            busy = false
                                            errorText = friendlyFirebaseAuthError(error)
                                        }
                                } else {
                                    auth.signInWithEmailAndPassword(cleanEmail, password)
                                        .addOnSuccessListener { authResult ->
                                            val signedInUser = authResult.user
                                            if (signedInUser == null) {
                                                auth.signOut()
                                                busy = false
                                                errorText = "Firebase could not load this account."
                                            } else {
                                                if (signedInUser.providerData.none { it.providerId == "google.com" } && !signedInUser.isEmailVerified) {
                                                    signedInUser.sendEmailVerification()
                                                        .addOnCompleteListener { verifyTask ->
                                                            auth.signOut()
                                                            setCastDooAuthProvider(context, "")
                                                            busy = false
                                                            errorText = if (verifyTask.isSuccessful) {
                                                                "Please verify $cleanEmail using the email link we just sent. Then sign in again. You only need to do this once."
                                                            } else {
                                                                "Your email is not verified. We could not resend the verification email: ${verifyTask.exception?.localizedMessage ?: "Please try again."}"
                                                            }
                                                        }
                                                } else {
                                                    setCastDooAuthProvider(context, "google")
                                                    db.collection("users").document(signedInUser.uid).get()
                                                        .addOnSuccessListener { profile ->
                                                            busy = false
                                                            if (profile.exists()) {
                                                                authenticated = true
                                                                errorText = ""
                                                            } else {
                                                                auth.signOut()
                                                                setCastDooAuthProvider(context, "")
                                                                errorText = "This Firebase account has no CastDoo profile. Please create a new account."
                                                            }
                                                        }
                                                        .addOnFailureListener { error ->
                                                            auth.signOut()
                                                            setCastDooAuthProvider(context, "")
                                                            busy = false
                                                            errorText = error.localizedMessage ?: "Could not verify your CastDoo profile."
                                                        }
                                                }
                                            }
                                        }
                                        .addOnFailureListener { error ->
                                            busy = false
                                            errorText = friendlyFirebaseAuthError(error)
                                        }
                                }
                            }
                        },
                        enabled = !busy && password.isNotBlank() && (if (authMode == "signup") email.contains("@") && username.isNotBlank() else identifier.contains("@")),
                        modifier = Modifier.fillMaxWidth().height(54.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CastDooPalette.Accent,
                            contentColor = CastDooPalette.LightSurface
                        )
                    ) {
                        if (busy) CircularProgressIndicator(Modifier.size(21.dp), strokeWidth = 2.dp, color = CastDooPalette.LightSurface)
                        else Text(
                            if (authMode == "signup") "Create account" else "Sign in",
                            fontSize = 15.sp, fontWeight = FontWeight.Bold
                        )
                    }
                    if (authMode == "login") {
                        TextButton(
                            onClick = {
                                val resetEmail = identifier.trim().lowercase()
                                if (!android.util.Patterns.EMAIL_ADDRESS.matcher(resetEmail).matches()) {
                                    errorText = "Enter your account email above, then tap Forgot password."
                                } else {
                                    busy = true
                                    errorText = ""
                                    auth.sendPasswordResetEmail(resetEmail)
                                        .addOnSuccessListener {
                                            busy = false
                                            authMailAddress = resetEmail
                                            authMailStatus = ""
                                            showResetPage = true
                                        }
                                        .addOnFailureListener { error ->
                                            busy = false
                                            errorText = friendlyFirebaseAuthError(error)
                                        }
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text("Forgot password?", color = CastDooPalette.Accent, fontSize = 13.sp)
                        }
                    }
                    } else {
                        Text(
                            "Welcome to CastDoo",
                            color = CastDooPalette.Text,
                            fontSize = 29.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.castDooEntrance(1)
                        )
                        Text(
                            "Your studio is ready. Sign in to stream, record and connect.",
                            color = CastDooPalette.Muted,
                            fontSize = 14.sp,
                            lineHeight = 21.sp,
                            modifier = Modifier.castDooEntrance(2)
                        )

                        LoginShowcase(Modifier.castDooEntrance(3))

                        val termsError = errorText.startsWith("Please accept")
                        Row(
                            Modifier.fillMaxWidth()
                                .graphicsLayer { translationX = shake.value }
                                .background(if (termsError) CastDooPalette.PinkTint else Color.Transparent, RoundedCornerShape(14.dp))
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .castDooEntrance(4),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = acceptedTerms,
                                onCheckedChange = {
                                    acceptedTerms = it
                                    CastDooFeedback.perform(context, CastDooCue.Toggle)
                                },
                                modifier = Modifier.size(26.dp),
                                colors = CheckboxDefaults.colors(
                                    checkedColor = CastDooPalette.Accent,
                                    uncheckedColor = if (termsError) CastDooPalette.Danger else CastDooPalette.Muted
                                )
                            )
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("I agree to the ", color = CastDooPalette.Muted, fontSize = 12.sp)
                                    Text("Terms & Conditions", color = CastDooPalette.Accent, fontSize = 12.sp,
                                        modifier = Modifier.clickable { openLegalPage(CASTDOO_TERMS_URL) })
                                }
                                Text("and have read the Privacy Policy", color = CastDooPalette.Muted, fontSize = 12.sp,
                                    modifier = Modifier.clickable { openLegalPage(CASTDOO_PRIVACY_URL) })
                            }
                        }

                        Button(
                            onClick = {
                                if (!acceptedTerms) {
                                    shakeTick++
                                    CastDooFeedback.perform(context, CastDooCue.Warning)
                                    errorText = "Please accept the Terms & Conditions and Privacy Policy first."
                                } else if (activity == null) {
                                    errorText = "Unable to open Google sign in."
                                } else {
                                    interacted = true
                                    CastDooFeedback.perform(context, CastDooCue.Select)
                                    busy = true
                                    errorText = ""
                                    val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                                        .requestEmail().requestIdToken(CASTDOO_WEB_CLIENT_ID).build()
                                    googleLauncher.launch(GoogleSignIn.getClient(activity, options).signInIntent)
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().height(54.dp).castDooEntrance(5),
                            shape = RoundedCornerShape(27.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CastDooPalette.Accent,
                                contentColor = Color.White
                            )
                        ) {
                            if (busy) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                            } else {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Surface(color = Color.White, shape = CircleShape, modifier = Modifier.size(26.dp)) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text("G", color = Color(0xFF4285F4), fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    Text("Continue with Google", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                CastDooFeedback.perform(context, CastDooCue.Select)
                                showEmailForm = true
                                authMode = "login"
                                acceptedTerms = false
                                errorText = ""
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().height(50.dp).castDooEntrance(6),
                            shape = RoundedCornerShape(25.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = CastDooPalette.Text)
                        ) {
                            Text("Continue with Email", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            "Google is the quickest way to get started. Email is also available.",
                            color = CastDooPalette.Muted,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                    AnimatedVisibility(visible = errorText.isNotBlank()) {
                        Surface(color = CastDooPalette.DangerSurface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(errorText, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = CastDooPalette.Danger, fontSize = 12.sp, lineHeight = 17.sp)
                        }
                    }
                    if (authMode == "signup") {
                        Text("We’ll send a one-time verification link to your email. Verify it before your first sign-in.", color = CastDooPalette.Muted, fontSize = 11.sp, lineHeight = 16.sp)
                    } else {
                        Text("Old Supabase email accounts need a new Firebase account. Their data is not transferred in this release.", color = CastDooPalette.Muted, fontSize = 11.sp, lineHeight = 16.sp)
                    }
                }
            }
        }
    }
}

private data class LoginFeature(val title: String, val line: String, val tint: Color)

/** Three tappable highlights that also rotate on their own until the person touches one. */
@Composable
private fun LoginShowcase(modifier: Modifier = Modifier) {
    val features = remember {
        listOf(
            LoginFeature("Go live", "Stream your phone screen to YouTube, Twitch, Kick and more.", CastDooPalette.BlueTint),
            LoginFeature("Record", "Capture your screen to a video on your phone without going live.", CastDooPalette.PinkTint),
            LoginFeature("Party", "Team up with friends and talk while you play.", CastDooPalette.LavenderTint)
        )
    }
    var index by remember { mutableIntStateOf(0) }
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(index, touched) {
        if (!touched) {
            delay(3200)
            index = (index + 1) % features.size
        }
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            features.forEachIndexed { i, feature ->
                val on = i == index
                val bg by animateColorAsState(if (on) feature.tint else CastDooPalette.SurfaceRaised, tween(250), label = "login-chip")
                Surface(
                    color = bg,
                    shape = RoundedCornerShape(50),
                    border = if (on) androidx.compose.foundation.BorderStroke(1.5.dp, CastDooPalette.Accent) else null,
                    modifier = Modifier.castDooPress(cue = CastDooCue.Select) { touched = true; index = i }
                ) {
                    Text(
                        feature.title, Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        color = CastDooPalette.Text, fontSize = 13.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium
                    )
                }
            }
        }
        Surface(
            color = CastDooPalette.Surface,
            shape = RoundedCornerShape(22.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
            modifier = Modifier.fillMaxWidth().castDooTouchTilt()
        ) {
            AnimatedContent(
                targetState = index,
                transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(180)) },
                label = "login-feature"
            ) { i ->
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LoginScene(i)
                    Spacer(Modifier.height(4.dp))
                    Text(features[i].title, color = CastDooPalette.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(features[i].line, color = CastDooPalette.Muted, fontSize = 14.sp, lineHeight = 20.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(top = 4.dp)) {
                        features.indices.forEach { dot ->
                            Surface(
                                color = if (dot == i) CastDooPalette.Accent else CastDooPalette.Rule,
                                shape = RoundedCornerShape(3.dp),
                                modifier = Modifier.size(width = if (dot == i) 18.dp else 6.dp, height = 6.dp)
                            ) {}
                        }
                    }
                }
            }
        }
    }
}

/** Small looping animation per feature so the login screen shows what the app does. */
@Composable
private fun LoginScene(kind: Int) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "login-scene")
    val phase by t.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(2400, easing = androidx.compose.animation.core.LinearEasing)), label = "phase")
    val pulse by t.animateFloat(0.35f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900), androidx.compose.animation.core.RepeatMode.Reverse), label = "pulse")
    val drift by t.animateFloat(-1f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(5200, easing = androidx.compose.animation.core.FastOutSlowInEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "drift")
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(116.dp).clip(RoundedCornerShape(16.dp)).background(CastDooPalette.LightBackground)) {
        val w = size.width; val h = size.height
        // soft drifting colour behind everything
        drawCircle(CastDooPalette.GlowBlue.copy(alpha = .28f), radius = h * .7f, center = androidx.compose.ui.geometry.Offset(w * (.25f + .06f * drift), h * .35f))
        drawCircle(CastDooPalette.GlowPink.copy(alpha = .26f), radius = h * .6f, center = androidx.compose.ui.geometry.Offset(w * (.78f - .06f * drift), h * .7f))
        val cx = w / 2f; val cy = h / 2f
        when (kind) {
            0 -> {
                // phone with live pill and an audio meter
                val pw = h * .62f; val ph = h * .86f
                drawRoundRect(CastDooPalette.Ink, topLeft = androidx.compose.ui.geometry.Offset(cx - pw / 2, cy - ph / 2), size = androidx.compose.ui.geometry.Size(pw, ph), cornerRadius = androidx.compose.ui.geometry.CornerRadius(14f, 14f))
                drawRoundRect(Brush.verticalGradient(listOf(CastDooPalette.Accent, CastDooPalette.AccentPink)), topLeft = androidx.compose.ui.geometry.Offset(cx - pw / 2 + 5f, cy - ph / 2 + 5f), size = androidx.compose.ui.geometry.Size(pw - 10f, ph - 10f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f, 10f))
                drawCircle(CastDooPalette.Danger.copy(alpha = pulse), radius = 6f, center = androidx.compose.ui.geometry.Offset(cx - pw / 2 + 18f, cy - ph / 2 + 18f))
                for (i in 0 until 5) {
                    val bar = .25f + .75f * kotlin.math.abs(kotlin.math.sin((phase * 2f + i * .23f) * Math.PI.toFloat()))
                    val bh = (ph * .3f) * bar
                    drawRoundRect(Color.White.copy(alpha = .9f), topLeft = androidx.compose.ui.geometry.Offset(cx - 24f + i * 12f, cy + ph * .3f - bh), size = androidx.compose.ui.geometry.Size(7f, bh), cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f, 3f))
                }
                // broadcast waves leaving the phone
                for (k in 0 until 2) {
                    val p = (phase + k * .5f) % 1f
                    drawCircle(CastDooPalette.Accent.copy(alpha = (1f - p) * .5f), radius = ph * .55f + p * w * .22f, center = androidx.compose.ui.geometry.Offset(cx, cy), style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
                }
            }
            1 -> {
                val r = h * .3f
                drawCircle(CastDooPalette.Surface, radius = r + 10f, center = androidx.compose.ui.geometry.Offset(cx, cy))
                drawArc(CastDooPalette.AccentPink, -90f, 360f * phase, false, topLeft = androidx.compose.ui.geometry.Offset(cx - r - 6f, cy - r - 6f), size = androidx.compose.ui.geometry.Size((r + 6f) * 2, (r + 6f) * 2), style = androidx.compose.ui.graphics.drawscope.Stroke(7f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                drawCircle(CastDooPalette.Danger.copy(alpha = pulse), radius = r * .6f, center = androidx.compose.ui.geometry.Offset(cx, cy))
            }
            else -> {
                // three friends with a speaking ripple on the middle one
                val tints = listOf(CastDooPalette.BlueTint, CastDooPalette.PinkTint, CastDooPalette.LavenderTint)
                val rr = h * .2f
                for (k in 0 until 2) {
                    val p = (phase + k * .5f) % 1f
                    drawCircle(CastDooPalette.Accent.copy(alpha = (1f - p) * .45f), radius = rr + p * rr * 1.4f, center = androidx.compose.ui.geometry.Offset(cx, cy), style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
                }
                listOf(-1, 1, 0).forEach { pos ->
                    val bob = if (pos == 0) 0f else 4f * kotlin.math.sin((phase + pos * .25f) * 2f * Math.PI.toFloat())
                    val c = androidx.compose.ui.geometry.Offset(cx + pos * rr * 1.7f, cy + bob)
                    drawCircle(tints[pos + 1], radius = rr, center = c)
                    drawCircle(Color.White.copy(alpha = .9f), radius = rr * .8f, center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
                    drawCircle(CastDooPalette.Ink.copy(alpha = .55f), radius = rr * .28f, center = androidx.compose.ui.geometry.Offset(c.x, c.y - rr * .15f))
                }
            }
        }
    }
}

@Composable
private fun AuthChoice(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        modifier = modifier.heightIn(min = 44.dp).clickable(onClick = onClick),
        color = if (selected) CastDooPalette.Accent else Color.Transparent,
        shape = RoundedCornerShape(11.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)) {
            Text(label, color = if (selected) Color.White else CastDooPalette.Muted,
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun AuthField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(label) },
        placeholder = { Text(hint) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = CastDooPalette.Accent,
            unfocusedBorderColor = CastDooPalette.Muted,
            focusedLabelColor = CastDooPalette.Accent
        )
    )
}

@Composable
private fun AuthInfoCard(title: String, body: String) {
    Column(
        Modifier.fillMaxWidth().background(CastDooPalette.Surface, RoundedCornerShape(16.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(title, color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(body, color = CastDooPalette.Muted, fontSize = 13.sp, lineHeight = 19.sp)
    }
}

@Composable
private fun PasswordRules(password: String) {
    val checks = listOf(
        "At least 8 characters" to (password.length >= 8),
        "One uppercase letter (A–Z)" to password.any { it.isUpperCase() },
        "One lowercase letter (a–z)" to password.any { it.isLowerCase() },
        "One number (0–9)" to password.any { it.isDigit() }
    )
    Column(
        Modifier.fillMaxWidth().background(CastDooPalette.Surface, RoundedCornerShape(14.dp)).padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Password strength", color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text("Complete each requirement. Checks turn green automatically.", color = CastDooPalette.Accent, fontSize = 11.sp)
        checks.forEach { (label, passed) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Box(
                    Modifier.size(20.dp).background(
                        if (passed) Color(0xFFE2F6E9) else Color(0xFFE8EDF5), CircleShape
                    ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (passed) "✓" else "•", color = if (passed) Color(0xFF168447) else CastDooPalette.Muted,
                        fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Text(label, color = if (passed) Color(0xFF168447) else CastDooPalette.Muted,
                    fontSize = 12.sp, fontWeight = if (passed) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

private fun passwordIsValid(value: String): Boolean =
    value.length >= 8 && value.any { it.isUpperCase() } && value.any { it.isLowerCase() } && value.any { it.isDigit() }

private fun deviceId(context: Context): String =
    Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        ?.takeIf { it.length >= 16 } ?: "castdoo-android-device"

private fun callCastDooFunction(payload: JSONObject): JSONObject {
    val request = Request.Builder()
        .url(SUPABASE_FUNCTION)
        .addHeader("apikey", SUPABASE_PUBLISHABLE_KEY)
        .addHeader("Content-Type", "application/json")
        .post(payload.toString().toRequestBody(jsonMedia))
        .build()
    authHttp.newCall(request).execute().use { response ->
        val body = response.body?.string().orEmpty()
        val json = runCatching { JSONObject(body) }.getOrElse { JSONObject() }
        if (!response.isSuccessful) {
            throw IllegalStateException(json.optString("error", "NETWORK_ERROR"))
        }
        return json
    }
}

private fun solveProof(nonce: String, device: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    var counter = 0L
    while (counter < 20_000_000L) {
        val proof = counter.toString()
        val hash = digest.digest("$nonce:$device:$proof".toByteArray(Charsets.UTF_8))
        if (hash[0].toInt() == 0 && hash[1].toInt() == 0) return proof
        counter++
    }
    throw IllegalStateException("SECURITY_CHECK_TIMEOUT")
}

private fun saveSupabaseSession(context: Context, response: JSONObject) {
    val session = response.optJSONObject("session") ?: throw IllegalStateException("SESSION_MISSING")
    val access = session.optString("access_token")
    val refresh = session.optString("refresh_token")
    if (access.isBlank() || refresh.isBlank()) throw IllegalStateException("SESSION_MISSING")
    val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
    val prefs = EncryptedSharedPreferences.create(
        context, "castdoo_supabase_session", masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )
    val profile = response.optJSONObject("profile") ?: JSONObject()
    val user = response.optJSONObject("user")
    user?.optString("email")?.takeIf { it.isNotBlank() }?.let { profile.put("email", it) }
    user?.optString("created_at")?.takeIf { it.isNotBlank() }?.let { profile.put("created_at", it) }
    prefs.edit()
        .putString("access_token", access)
        .putString("refresh_token", refresh)
        .putString("profile", profile.toString())
        .putLong("expires_at", session.optLong("expires_at", System.currentTimeMillis() / 1000 + session.optLong("expires_in", 3600)))
        .apply()
    setCastDooAuthProvider(context, "supabase")
}

internal fun getCastDooSupabaseAccessToken(context: Context): String? {
    if (!restoreSupabaseSession(context)) return null
    return runCatching {
        val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        val prefs = EncryptedSharedPreferences.create(
            context, "castdoo_supabase_session", masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        prefs.getString("access_token", null)?.takeIf { it.isNotBlank() }
    }.getOrNull()
}

private fun restoreSupabaseSession(context: Context): Boolean {
    return runCatching {
        val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        val prefs = EncryptedSharedPreferences.create(
            context, "castdoo_supabase_session", masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        val access = prefs.getString("access_token", null).orEmpty()
        val refresh = prefs.getString("refresh_token", null).orEmpty()
        if (access.isBlank() || refresh.isBlank()) return false
        val expiresAt = prefs.getLong("expires_at", 0L)
        if (expiresAt > System.currentTimeMillis() / 1000 + 60) return true
        val body = JSONObject().put("refresh_token", refresh)
        val request = Request.Builder()
            .url("$SUPABASE_URL/auth/v1/token?grant_type=refresh_token")
            .addHeader("apikey", SUPABASE_PUBLISHABLE_KEY)
            .addHeader("Content-Type", "application/json")
            .post(body.toString().toRequestBody(jsonMedia))
            .build()
        authHttp.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                prefs.edit().clear().apply()
                return false
            }
            val renewed = JSONObject(response.body?.string().orEmpty())
            val newAccess = renewed.optString("access_token")
            val newRefresh = renewed.optString("refresh_token")
            if (newAccess.isBlank() || newRefresh.isBlank()) return false
            prefs.edit()
                .putString("access_token", newAccess)
                .putString("refresh_token", newRefresh)
                .putLong("expires_at", renewed.optLong("expires_at", System.currentTimeMillis() / 1000 + renewed.optLong("expires_in", 3600)))
                .apply()
            true
        }
    }.getOrDefault(false)
}

internal fun readCastDooSupabaseProfile(context: Context): JSONObject? = runCatching {
    val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
    val prefs = EncryptedSharedPreferences.create(
        context, "castdoo_supabase_session", masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )
    prefs.getString("profile", null)?.takeIf { it.isNotBlank() }?.let(::JSONObject)
}.getOrNull()

internal fun setCastDooAuthProvider(context: Context, provider: String) {
    context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
        .edit().putString("active_provider", provider).apply()
}

internal fun clearCastDooSupabaseSession(context: Context) {
    runCatching {
        val masterKey = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        val prefs = EncryptedSharedPreferences.create(
            context, "castdoo_supabase_session", masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        prefs.edit().clear().apply()
    }
    context.getSharedPreferences("castdoo_auth_state", Context.MODE_PRIVATE)
        .edit()
        .putString("active_provider", "")
        .putLong("signed_out_at", System.currentTimeMillis())
        .apply()
}

private fun friendlyAuthError(code: String): String = when (code) {
    "INVALID_CREDENTIALS" -> "Email/username or password is incorrect."
    "INVALID_EMAIL" -> "Enter a valid email address."
    "INVALID_USERNAME" -> "Username must be 3–24 letters, numbers, dots or underscores."
    "WEAK_PASSWORD" -> "Use 8+ characters with uppercase, lowercase and a number."
    "USERNAME_TAKEN" -> "That username is already taken. Try another."
    "RATE_LIMITED" -> "Too many signup attempts. Please try again later."
    "CHALLENGE_INVALID", "CHALLENGE_REQUIRED" -> "Security check expired. Please try again."
    "SECURITY_CHECK_TIMEOUT" -> "Could not complete the security check. Try again."
    "SESSION_MISSING" -> "Account created, but the session could not be saved. Please sign in."
    "AUTH_CLIENT_NOT_CONFIGURED" -> "Account sign-in is temporarily unavailable."
    else -> "Could not complete sign-in. Please check your details and connection."
}

private fun friendlyFirebaseAuthError(error: Exception): String {
    val code = (error as? com.google.firebase.auth.FirebaseAuthException)?.errorCode.orEmpty()
    return when (code) {
        "ERROR_EMAIL_ALREADY_IN_USE" -> "An account already exists with this email. Try signing in."
        "ERROR_INVALID_EMAIL" -> "Enter a valid email address."
        "ERROR_WEAK_PASSWORD" -> "Use 8+ characters with uppercase, lowercase and a number."
        "ERROR_USER_NOT_FOUND", "ERROR_INVALID_CREDENTIAL", "ERROR_WRONG_PASSWORD" ->
            "Email/password did not match a Firebase account. If you used the old Supabase login, choose Create account."
        "ERROR_TOO_MANY_REQUESTS" -> "Too many attempts. Please wait and try again."
        else -> error.localizedMessage ?: "Could not complete Firebase sign-in. Please try again."
    }
}

private fun createCastDooProfile(
    db: FirebaseFirestore,
    user: FirebaseUser,
    providerId: String = "google.com",
    username: String? = null,
    displayName: String? = null,
    onComplete: (Boolean, String) -> Unit
) {
    val userRef = db.collection("users").document(user.uid)
    val normalizedUsername = username?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
    val usernameRef = normalizedUsername?.let { db.collection("usernames").document(it) }
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
    db.runTransaction { transaction ->
        val existing = transaction.get(userRef)
        if (existing.exists()) return@runTransaction true
        val publicId = buildString {
            repeat(6) { append(alphabet[Random.nextInt(alphabet.length)]) }
        }
        val publicIdRef = db.collection("publicIds").document(publicId)
        val claimedPublicId = transaction.get(publicIdRef)
        val claimedUsername = usernameRef?.let { transaction.get(it) }
        if (claimedPublicId.exists()) throw IllegalStateException("A user ID collision occurred. Please try signing in again.")
        if (claimedUsername?.exists() == true) throw IllegalStateException("USERNAME_TAKEN")
        val now = FieldValue.serverTimestamp()
        val profile = hashMapOf<String, Any?>(
            "uid" to user.uid,
            "publicId" to publicId,
            "displayName" to (displayName?.takeIf { it.isNotBlank() } ?: user.displayName?.takeIf { it.isNotBlank() } ?: user.email?.substringBefore("@") ?: "CastDoo User").take(60),
            "email" to user.email,
            "photoUrl" to user.photoUrl?.toString(),
            "createdAt" to now,
            "updatedAt" to now,
            "termsAcceptedAt" to now,
            "termsVersion" to CASTDOO_TERMS_VERSION,
            "provider" to providerId,
            "accountStatus" to "active"
        )
        if (normalizedUsername != null) {
            profile["username"] = username!!.trim()
            profile["usernameLower"] = normalizedUsername
        }
        transaction.set(publicIdRef, mapOf("uid" to user.uid, "createdAt" to FieldValue.serverTimestamp()))
        if (usernameRef != null) {
            transaction.set(usernameRef, mapOf("uid" to user.uid, "createdAt" to FieldValue.serverTimestamp()))
        }
        transaction.set(userRef, profile, SetOptions.merge())
        true
    }.addOnSuccessListener { onComplete(true, "") }
        .addOnFailureListener { error ->
            val firestoreCode = (error as? com.google.firebase.firestore.FirebaseFirestoreException)?.code?.name
                ?: "UNKNOWN"
            android.util.Log.e(
                "CastDooSignup",
                "Profile transaction failed (code=$firestoreCode, uid=${user.uid.take(6)}…)",
                error
            )
            val userMessage = when {
                error.message == "USERNAME_TAKEN" ->
                    "That username is already taken. Try another."
                firestoreCode == "PERMISSION_DENIED" ->
                    "Firebase blocked the profile save. Publish the CastDoo Firestore rules to the same Firebase project used by this app. (PERMISSION_DENIED)"
                else ->
                    "Could not save your CastDoo profile ($firestoreCode): ${error.localizedMessage ?: "Please try again."}"
            }
            onComplete(false, userMessage)
        }
}
