package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.TranslationSession
import com.example.data.model.UiLanguage
import com.example.data.model.findLanguageOption
import com.example.localization.stringsFor
import com.example.ui.components.StudioGlassCard
import com.example.ui.viewmodel.UiState

@Composable
fun HistoryScreen(
    sessionsState: UiState<List<TranslationSession>>,
    uiLanguage: UiLanguage,
    onRenameSession: (String, String) -> Unit,
    onDeleteSession: (String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val strings = remember(uiLanguage) { stringsFor(uiLanguage) }
    val context = LocalContext.current
    var renamingSession by remember { mutableStateOf<TranslationSession?>(null) }
    var renameText by remember { mutableStateOf("") }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .align(Alignment.TopCenter)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Text(
                text = strings.historyTitle,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = strings.historySubtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))

            when (sessionsState) {
                is UiState.Loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                is UiState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = sessionsState.message,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
                is UiState.Success -> {
                    if (sessionsState.data.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = strings.noHistoryYet,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(48.dp)
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = strings.noHistoryYet,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = strings.noHistoryHint,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(sessionsState.data, key = { it.id }) { session ->
                                SessionHistoryCard(
                                    session = session,
                                    uiLanguage = uiLanguage,
                                    onRenameClick = {
                                        renamingSession = session
                                        renameText = session.title
                                    },
                                    onCopyClick = {
                                        val fullText = buildString {
                                            appendLine(session.title)
                                            appendLine()
                                            session.segments.forEach { seg ->
                                                appendLine("${strings.originalLabel}: ${seg.original}")
                                                appendLine("${strings.dubbedLabel}: ${seg.translated}")
                                                appendLine()
                                            }
                                        }
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText(session.title, fullText))
                                        onShowMessage(strings.copiedToast)
                                    },
                                    onDeleteClick = { onDeleteSession(session.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (renamingSession != null) {
        AlertDialog(
            onDismissRequest = { renamingSession = null },
            title = { Text(strings.renameSession) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { if (it.length <= 120) renameText = it },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_session_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = renamingSession
                        if (target != null && renameText.isNotBlank()) {
                            onRenameSession(target.id, renameText)
                            renamingSession = null
                        }
                    },
                    enabled = renameText.isNotBlank()
                ) {
                    Text(strings.saveLabel)
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingSession = null }) {
                    Text(strings.cancelLabel)
                }
            }
        )
    }
}

@Composable
private fun SessionHistoryCard(
    session: TranslationSession,
    uiLanguage: UiLanguage,
    onRenameClick: () -> Unit,
    onCopyClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val strings = remember(uiLanguage) { stringsFor(uiLanguage) }
    val src = findLanguageOption(session.sourceLang)
    val tgt = findLanguageOption(session.targetLang)
    var expanded by remember { mutableStateOf(false) }

    StudioGlassCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        contentPadding = 16.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${src.flagEmoji} → ${tgt.flagEmoji} • ${session.segmentCount} ${strings.segmentsCountSuffix} • ${session.durationSeconds}${strings.secondsSuffix}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = session.title,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (session.previewTranslated.isNotBlank() && !expanded) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = session.previewTranslated,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(modifier = Modifier.padding(top = 12.dp)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(10.dp))
                session.segments.forEach { seg ->
                    Text(
                        text = seg.original,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = seg.translated,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            IconButton(
                onClick = onRenameClick,
                modifier = Modifier.testTag("rename_session_${session.id}")
            ) {
                Icon(Icons.Rounded.Edit, contentDescription = strings.renameSession)
            }
            IconButton(
                onClick = onCopyClick,
                modifier = Modifier.testTag("copy_session_${session.id}")
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = strings.copyTranscript)
            }
            IconButton(
                onClick = onDeleteClick,
                modifier = Modifier.testTag("delete_session_${session.id}")
            ) {
                Icon(
                    Icons.Rounded.DeleteOutline,
                    contentDescription = strings.deleteLabel,
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
