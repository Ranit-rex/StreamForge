package app.streamforge.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun EditDrafts(session: EditorSession, dismiss: () -> Unit) {
    var input by remember { mutableStateOf("") }
    var remove by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<String?>(null) }
    val name = input.trim()
    val selected = remove ?: open
    if (selected != null) {
        AlertDialog(onDismissRequest = { remove = null; open = null },
            title = { Text(if (remove != null) "Remove saved draft?" else "Open saved draft?") },
            text = {
                Text(if (remove != null) "Remove “$selected” from your drafts? Your original media will stay on this device."
                else "This will replace the current timeline with “$selected”. Save a copy first to keep both edits.")
            },
            confirmButton = {
                TextButton(onClick = {
                    if (remove != null) {
                        session.removeCopy(selected)
                        remove = null
                    } else {
                        session.openCopy(selected)
                        dismiss()
                    }
                }) { Text(if (remove != null) "Remove" else "Open") }
            },
            dismissButton = { TextButton(onClick = { remove = null; open = null }) { Text("Cancel") } })
        return
    }

    AlertDialog(onDismissRequest = dismiss,
        title = { Text("My drafts") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("The current timeline saves automatically. Keep the source files on your phone to reopen a draft.", fontSize = 14.sp)
                if (session.project.clips.isNotEmpty()) {
                    OutlinedTextField(input, { input = it.take(48) }, singleLine = true, label = { Text("Draft name") },
                        isError = name in session.savedNames, modifier = Modifier.fillMaxWidth())
                    if (name in session.savedNames) Text("Choose another name.", color = MaterialTheme.colorScheme.error)
                    Button(enabled = name.isNotBlank() && name !in session.savedNames, onClick = {
                        session.saveCopy(name)
                        input = ""
                    }) { Text("Save a copy") }
                }
                if (session.savedNames.isEmpty()) Text("No saved copies yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                session.savedNames.forEach { draft ->
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(modifier = Modifier.weight(1f), onClick = {
                            if (session.project.clips.isEmpty()) {
                                session.openCopy(draft)
                                dismiss()
                            } else open = draft
                        }) { Text(draft) }
                        TextButton(onClick = { remove = draft }) { Text("Remove") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text("Done") } })
}
