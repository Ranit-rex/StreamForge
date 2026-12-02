package app.streamforge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions

private data class CastDooFriendRow(
    val id: String,
    val uid: String,
    val name: String,
    val photoUrl: String,
    val publicId: String,
    val pending: Boolean
)

@Composable
fun CastDooFriendsSection() {
    val user = FirebaseAuth.getInstance().currentUser
    val uid = user?.uid
    val db = remember { FirebaseFirestore.getInstance() }
    var friends by remember(uid) { mutableStateOf(emptyList<CastDooFriendRow>()) }
    var incoming by remember(uid) { mutableStateOf(emptyList<CastDooFriendRow>()) }
    var publicId by remember(uid) { mutableStateOf("") }
    var addCode by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    var busyId by remember { mutableStateOf("") }

    DisposableEffect(uid) {
        if (uid == null) return@DisposableEffect onDispose { }
        db.collection("users").document(uid).get()
            .addOnSuccessListener { doc ->
                publicId = doc.getString("publicId").orEmpty()
                val profile = hashMapOf<String, Any>(
                    "uid" to uid,
                    "publicId" to publicId,
                    "displayName" to (doc.getString("displayName") ?: user?.displayName ?: "CastDoo User"),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                (doc.getString("photoUrl") ?: user?.photoUrl?.toString())?.let { profile["photoUrl"] = it }
                db.collection("publicProfiles").document(uid).set(profile, SetOptions.merge())
            }
        val registration = db.collection("friendships").whereArrayContains("members", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    feedback = error.localizedMessage ?: "Friends could not be loaded."
                    return@addSnapshotListener
                }
                val rows = snapshot?.documents.orEmpty()
                friends = rows.filter { it.getString("status") == "accepted" }.mapNotNull { doc ->
                    val from = doc.getString("fromUid").orEmpty()
                    val isSender = from == uid
                    CastDooFriendRow(
                        id = doc.id,
                        uid = if (isSender) doc.getString("toUid").orEmpty() else doc.getString("fromUid").orEmpty(),
                        name = doc.getString(if (isSender) "toName" else "fromName") ?: "CastDoo User",
                        photoUrl = doc.getString(if (isSender) "toPhoto" else "fromPhoto").orEmpty(),
                        publicId = doc.getString(if (isSender) "toPublicId" else "fromPublicId").orEmpty(),
                        pending = false
                    )
                }
                incoming = rows.filter { it.getString("status") == "pending" && it.getString("toUid") == uid }.map { doc ->
                    CastDooFriendRow(
                        id = doc.id,
                        uid = doc.getString("fromUid").orEmpty(),
                        name = doc.getString("fromName") ?: "CastDoo User",
                        photoUrl = doc.getString("fromPhoto").orEmpty(),
                        publicId = doc.getString("fromPublicId").orEmpty(),
                        pending = true
                    )
                }
            }
        onDispose { registration.remove() }
    }

    if (showAdd) AlertDialog(
        onDismissRequest = { if (!adding) showAdd = false },
        title = { Text("Add a friend") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Enter their 5 character CastDoo ID. You can have up to 6 friends.", color = CastDooPalette.Muted, fontSize = 12.sp)
                OutlinedTextField(
                    value = addCode,
                    onValueChange = { addCode = it.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(5) },
                    label = { Text("CastDoo ID") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters)
                )
            }
        },
        confirmButton = {
            TextButton(enabled = !adding && addCode.length == 5, onClick = {
                val me = uid ?: return@TextButton
                adding = true
                feedback = ""
                db.collection("publicIds").document(addCode).get()
                    .addOnSuccessListener { idDoc ->
                        val friendUid = idDoc.getString("uid")
                        if (friendUid.isNullOrBlank()) {
                            adding = false
                            feedback = "No account found with that ID."
                            return@addOnSuccessListener
                        }
                        if (friendUid == me) {
                            adding = false
                            feedback = "You cannot add your own account."
                            return@addOnSuccessListener
                        }
                        db.collection("friendships").whereArrayContains("members", me).get()
                            .addOnSuccessListener { existing ->
                                val accepted = existing.documents.filter { it.getString("status") == "accepted" }
                                if (accepted.size >= 6) {
                                    adding = false
                                    feedback = "Friend limit reached. Remove a friend first."
                                    return@addOnSuccessListener
                                }
                                val pairId = listOf(me, friendUid).sorted().joinToString("_")
                                val existingPair = existing.documents.firstOrNull { it.id == pairId }
                                if (existingPair != null) {
                                    adding = false
                                    feedback = when (existingPair.getString("status")) {
                                        "accepted" -> "You are already friends."
                                        "pending" -> "A friend request already exists."
                                        else -> "This friend request was already handled."
                                    }
                                    return@addOnSuccessListener
                                }
                                db.collection("publicProfiles").document(friendUid).get()
                                    .addOnSuccessListener { profile ->
                                        val currentName = user?.displayName ?: "CastDoo User"
                                        val currentPhoto = user?.photoUrl?.toString().orEmpty()
                                        val targetName = profile.getString("displayName") ?: "CastDoo User"
                                        val targetPhoto = profile.getString("photoUrl").orEmpty()
                                        val targetPublicId = profile.getString("publicId") ?: addCode
                                        val data = hashMapOf<String, Any>(
                                            "members" to listOf(me, friendUid),
                                            "fromUid" to me, "toUid" to friendUid,
                                            "fromName" to currentName, "fromPhoto" to currentPhoto,
                                            "fromPublicId" to publicId,
                                            "toName" to targetName, "toPhoto" to targetPhoto,
                                            "toPublicId" to targetPublicId,
                                            "status" to "pending", "createdBy" to me,
                                            "createdAt" to FieldValue.serverTimestamp()
                                        )
                                        db.collection("friendships").document(pairId).set(data)
                                            .addOnSuccessListener {
                                                adding = false
                                                showAdd = false
                                                addCode = ""
                                                feedback = "Friend request sent."
                                            }.addOnFailureListener { error ->
                                                adding = false
                                                feedback = error.localizedMessage ?: "Could not send friend request."
                                            }
                                    }.addOnFailureListener { error ->
                                        adding = false
                                        feedback = error.localizedMessage ?: "Could not load that profile."
                                    }
                            }.addOnFailureListener { error ->
                                adding = false
                                feedback = error.localizedMessage ?: "Could not check your friend list."
                            }
                    }.addOnFailureListener { error ->
                        adding = false
                        feedback = error.localizedMessage ?: "Could not find that CastDoo ID."
                    }
            }) { Text(if (adding) "Sending…" else "Send request") }
        },
        dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
    )

    val context = LocalContext.current
    var removeTarget by remember { mutableStateOf<CastDooFriendRow?>(null) }
    removeTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = { Text("Remove ${target.name}?") },
            text = { Text("They will be removed from your friends. You can add them again with their CastDoo ID.") },
            confirmButton = {
                TextButton(onClick = {
                    removeTarget = null
                    busyId = target.id
                    db.collection("friendships").document(target.id).delete()
                        .addOnSuccessListener { busyId = ""; feedback = "Friend removed." }
                        .addOnFailureListener { busyId = ""; feedback = it.localizedMessage ?: "Could not remove friend." }
                }) { Text("Remove", color = CastDooPalette.Danger) }
            },
            dismissButton = { TextButton(onClick = { removeTarget = null }) { Text("Keep friend") } }
        )
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Surface(
            color = CastDooPalette.Surface,
            shape = RoundedCornerShape(24.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Friends", color = CastDooPalette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("${friends.size} of 6 added", color = CastDooPalette.Muted, fontSize = 13.sp)
                    }
                    Surface(
                        color = if (friends.size < 6) CastDooPalette.Accent else CastDooPalette.SurfaceRaised,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.castDooPress(enabled = friends.size < 6, cue = CastDooCue.Select) { showAdd = true }
                    ) {
                        Text(
                            "Add friend", Modifier.padding(horizontal = 18.dp, vertical = 11.dp),
                            color = if (friends.size < 6) CastDooPalette.LightSurface else CastDooPalette.Muted,
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { friends.size / 6f },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = CastDooPalette.Accent,
                    trackColor = CastDooPalette.SurfaceRaised
                )
            }
        }

        if (incoming.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Requests (${incoming.size})", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
                Surface(
                    color = CastDooPalette.PinkTint,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        incoming.forEachIndexed { index, friend ->
                            if (index > 0) HorizontalDivider(Modifier.padding(start = 72.dp), color = CastDooPalette.Rule)
                            FriendRow(friend, trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(enabled = busyId != friend.id, onClick = {
                                        busyId = friend.id
                                        db.collection("friendships").document(friend.id).update("status", "declined")
                                            .addOnSuccessListener { busyId = ""; feedback = "Request declined." }
                                            .addOnFailureListener { busyId = ""; feedback = it.localizedMessage ?: "Could not decline request." }
                                    }) { Text("Decline", color = CastDooPalette.Muted, fontSize = 13.sp) }
                                    Surface(
                                        color = CastDooPalette.Accent,
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier.castDooPress(enabled = busyId != friend.id, cue = CastDooCue.Success) {
                                            busyId = friend.id
                                            val me = uid
                                            if (me == null) {
                                                busyId = ""
                                                feedback = "Sign in again to accept requests."
                                            } else {
                                                db.collection("friendships").whereArrayContains("members", me).get()
                                                    .addOnSuccessListener { current ->
                                                        val count = current.documents.count { it.getString("status") == "accepted" }
                                                        if (count >= 6) {
                                                            busyId = ""
                                                            feedback = "Friend limit reached. Remove a friend first."
                                                        } else {
                                                            db.collection("friendships").document(friend.id).update("status", "accepted")
                                                                .addOnSuccessListener { busyId = ""; feedback = "Friend added." }
                                                                .addOnFailureListener { busyId = ""; feedback = it.localizedMessage ?: "Could not accept request." }
                                                        }
                                                    }.addOnFailureListener { busyId = ""; feedback = it.localizedMessage ?: "Could not check your friend limit." }
                                            }
                                        }
                                    ) { Text("Accept", Modifier.padding(horizontal = 14.dp, vertical = 8.dp), color = CastDooPalette.LightSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                                }
                            })
                        }
                    }
                }
            }
        }

        if (friends.isEmpty()) {
            Surface(color = CastDooPalette.LavenderTint, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("No friends yet", color = CastDooPalette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Share your CastDoo ID with a friend, or add them with theirs.",
                        color = CastDooPalette.Muted, fontSize = 13.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Your friends", color = CastDooPalette.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
                Surface(
                    color = CastDooPalette.Surface,
                    shape = RoundedCornerShape(22.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, CastDooPalette.Rule),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        friends.forEachIndexed { index, friend ->
                            if (index > 0) HorizontalDivider(Modifier.padding(start = 72.dp), color = CastDooPalette.Rule)
                            FriendRow(friend, trailing = {
                                TextButton(enabled = busyId != friend.id, onClick = { removeTarget = friend }) {
                                    Text("Remove", color = CastDooPalette.Danger, fontSize = 13.sp)
                                }
                            })
                        }
                    }
                }
            }
        }

        if (publicId.isNotBlank()) {
            Surface(
                color = CastDooPalette.SurfaceRaised,
                shape = RoundedCornerShape(50),
                modifier = Modifier.align(Alignment.CenterHorizontally).castDooPress(cue = CastDooCue.Success) {
                    val manager = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    manager?.setPrimaryClip(android.content.ClipData.newPlainText("CastDoo ID", publicId))
                    feedback = "ID copied."
                }
            ) {
                Text("Your ID $publicId · tap to copy", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), color = CastDooPalette.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (feedback.isNotBlank()) {
            Text(feedback, color = CastDooPalette.Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 4.dp))
        }
        BlockedUsersSection()
    }
}

@Composable
private fun FriendRow(friend: CastDooFriendRow, trailing: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(CastDooPalette.BlueTint), contentAlignment = Alignment.Center) {
            if (friend.photoUrl.isNotBlank()) AsyncImage(friend.photoUrl, contentDescription = "Friend profile photo", modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
            else Text(friend.name.firstOrNull()?.uppercase() ?: "C", color = CastDooPalette.Accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(friend.name, color = CastDooPalette.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text("ID ${friend.publicId}", color = CastDooPalette.Muted, fontSize = 12.sp, maxLines = 1)
            UserSafetyActions(targetName = friend.name, targetUid = friend.uid, source = "friends", compact = true)
        }
        trailing()
    }
}
