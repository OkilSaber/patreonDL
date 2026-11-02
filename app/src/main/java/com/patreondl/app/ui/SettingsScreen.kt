package com.patreondl.app.ui

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun SettingsScreen(folder: String?, onBack: () -> Unit, onPickFolder: () -> Unit, onLogout: () -> Unit) {
    var confirmLogout by remember { mutableStateOf(false) }
    val line = LocalDockColors.current.muted

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("Te déconnecter ?") },
            text = { Text("La file est vidée et le cookie effacé. Les fichiers déjà téléchargés restent dans ton dossier.") },
            confirmButton = {
                TextButton(onClick = { confirmLogout = false; onLogout() }) { Text("Me déconnecter") }
            },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("Annuler") } },
        )
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).navigationBarsPadding()
            .verticalScroll(rememberScrollState()),
    ) {
        Column(Modifier.fillMaxWidth().background(Cobalt).statusBarsPadding().padding(bottom = 16.dp)) {
            Row(Modifier.padding(start = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = Color.White) }
            }
            Text("Réglages", style = MaterialTheme.typography.displaySmall, color = Color.White, modifier = Modifier.padding(horizontal = 16.dp))
        }

        Text("Dossier", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp))
        Text(
            folder?.let(::folderLabel) ?: "Aucun dossier choisi",
            style = MaterialTheme.typography.bodyMedium,
            color = line,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        Text(
            "Après un changement de dossier, le prochain téléchargement repart de zéro.",
            style = MaterialTheme.typography.bodySmall,
            color = line,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        OutlinedButton(
            onClick = onPickFolder,
            shape = Square,
            border = BorderStroke(1.dp, line),
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp).heightIn(min = 48.dp),
        ) {
            Text(if (folder == null) "Choisir un dossier" else "Changer de dossier", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onBackground)
        }

        Text("Compte", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 28.dp))
        OutlinedButton(
            onClick = { confirmLogout = true },
            shape = Square,
            border = BorderStroke(1.dp, line),
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp).heightIn(min = 48.dp),
        ) {
            Text("Me déconnecter", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
        }

        Text(
            "PatreonDL utilise l'API web non officielle de Patreon et ne récupère que ce que ton compte peut déjà voir. " +
                "Les vidéos protégées par DRM sont ignorées, et les vidéos YouTube ou Vimeo sont gardées sous forme de lien. " +
                "Inspiré de gallery-dl et patreon-dl.",
            style = MaterialTheme.typography.bodySmall,
            color = line,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 16.dp),
        )
    }
}

private fun folderLabel(uri: String): String =
    Uri.decode(uri).substringAfterLast("/tree/").substringAfterLast(":").ifEmpty { "Racine du stockage" }
