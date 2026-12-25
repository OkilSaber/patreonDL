package com.patreondl.app.ui

import android.net.Uri
import android.text.format.Formatter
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.patreondl.app.BuildConfig
import com.patreondl.app.data.ArchiveDisplay
import com.patreondl.app.data.Settings
import com.patreondl.app.update.Release
import com.patreondl.app.update.UpdateState
import java.io.File

@Composable
fun SettingsScreen(
    folder: String?,
    settings: Settings,
    update: UpdateState,
    cacheBytes: Long?,
    onBack: () -> Unit,
    onPickFolder: () -> Unit,
    onLogout: () -> Unit,
    onChange: ((Settings) -> Settings) -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: (Release) -> Unit,
    onInstallUpdate: (File) -> Unit,
    onMeasureCache: () -> Unit,
    onClearCache: () -> Unit,
) {
    LaunchedEffect(Unit) { onMeasureCache() }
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

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxWidth().background(Cobalt).statusBarsPadding().padding(bottom = 16.dp)) {
            Row(Modifier.padding(start = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = Color.White) }
            }
            Text("Réglages", style = MaterialTheme.typography.displaySmall, color = Color.White, modifier = Modifier.padding(horizontal = 16.dp))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()) {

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

            SectionTitle("Archives ZIP")
            Hint("Les archives sont extraites dès leur téléchargement. Dans la galerie, leur contenu apparaît :")
            Choice("Dans un dossier à ouvrir", settings.archiveDisplay == ArchiveDisplay.FOLDER) {
                onChange { it.copy(archiveDisplay = ArchiveDisplay.FOLDER) }
            }
            Choice("Mélangé aux autres médias", settings.archiveDisplay == ArchiveDisplay.FLAT) {
                onChange { it.copy(archiveDisplay = ArchiveDisplay.FLAT) }
            }
            Toggle("Garder le fichier ZIP après extraction", null, settings.keepArchives) { value ->
                onChange { it.copy(keepArchives = value) }
            }

            SectionTitle("Cache des aperçus")
            Hint(
                (cacheBytes?.let { Formatter.formatShortFileSize(LocalContext.current, it) } ?: "Calcul en cours") +
                    ". Tes téléchargements ne sont pas concernés.",
            )
            Action("Vider le cache", onClearCache)

            SectionTitle("Mises à jour")
            Hint("Version ${BuildConfig.VERSION_NAME}" + updateLabel(update))
            when (update) {
                is UpdateState.Available -> Action("Télécharger la version ${update.release.version}") { onDownloadUpdate(update.release) }
                is UpdateState.Ready -> Action("Installer la version ${update.release.version}") { onInstallUpdate(update.file) }
                is UpdateState.Downloading, UpdateState.Checking -> Unit
                else -> Action("Vérifier maintenant", onCheckUpdates)
            }
            Toggle("Vérifier automatiquement", "À l'ouverture de l'app, au plus une fois par heure.", settings.autoCheckUpdates) { value ->
                onChange { it.copy(autoCheckUpdates = value) }
            }
            Toggle(
                "Télécharger automatiquement",
                if (settings.autoCheckUpdates) "Android demande toujours ton accord pour installer." else "Nécessite la vérification automatique.",
                settings.autoDownloadUpdates && settings.autoCheckUpdates,
            ) { value ->
                // Télécharger tout seul suppose de vérifier tout seul.
                onChange { it.copy(autoDownloadUpdates = value, autoCheckUpdates = it.autoCheckUpdates || value) }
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
}

private fun updateLabel(update: UpdateState): String = when (update) {
    UpdateState.Idle -> ""
    UpdateState.Checking -> " · vérification en cours"
    UpdateState.UpToDate -> " · à jour"
    is UpdateState.Available -> " · version ${update.release.version} disponible"
    is UpdateState.Downloading -> " · téléchargement" + (update.percent?.let { " $it %" } ?: " en cours")
    is UpdateState.Ready -> " · version ${update.release.version} prête"
    is UpdateState.Failed -> ". ${update.message}"
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 28.dp))
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = LocalDockColors.current.muted,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
private fun Action(text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = Square,
        border = BorderStroke(1.dp, LocalDockColors.current.muted),
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 6.dp).heightIn(min = 48.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onBackground)
    }
}

@Composable
private fun Choice(text: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect).heightIn(min = 48.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = MaterialTheme.colorScheme.onBackground,
                unselectedColor = LocalDockColors.current.muted,
            ),
        )
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun Toggle(text: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = LocalDockColors.current.muted) }
        }
        Switch(checked, onCheckedChange = null)
    }
}

private fun folderLabel(uri: String): String =
    Uri.decode(uri).substringAfterLast("/tree/").substringAfterLast(":").ifEmpty { "Racine du stockage" }
