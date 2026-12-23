package sh.kettu.android.ui.home

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.theme.KettuType
import sh.kettu.android.theme.Palette
import sh.kettu.android.ui.common.AlertDialog
import sh.kettu.android.ui.common.KettuDialogTextField
import sh.kettu.android.ui.common.LocalDustCoordinator
import sh.kettu.android.ui.projects.EditProjectSheet
import sh.kettu.android.ui.projects.ImportSessionsSheet
import sh.kettu.android.ui.projects.ProjectRemovalDialog

/** The questions and sheets the rows of a list open. */
@Composable
internal fun HomeAskSheets(app: AppModel, asks: HomeAsks) {
    val colors = Palette.colors
    val context = LocalContext.current
    val dustCoordinator = LocalDustCoordinator.current

    asks.editingProject?.let { (host, project) ->
        EditProjectSheet(
            host = host,
            project = project,
            onDismiss = { asks.editingProject = null },
        )
    }

    asks.importingInto?.let { (host, project) ->
        ImportSessionsSheet(
            host = host,
            project = project,
            onDismiss = { asks.importingInto = null },
            onImported = { count ->
                app.showToast(KettuStrings.tf("Imported %d sessions", count))
            },
        )
    }

    asks.archivingProject?.let { (host, project) ->
        ArchiveProjectConfirmDialog(
            app = app,
            host = host,
            project = project,
            onDismiss = { asks.archivingProject = null },
        )
    }

    asks.archivingSession?.let { ask ->
        ArchiveSessionConfirmSheet(
            ask = ask,
            app = app,
            onDismiss = { asks.archivingSession = null },
        )
    }

    asks.removingProject?.let { (host, project) ->
        ProjectRemovalDialog(
            host = host,
            project = project,
            onDismiss = { asks.removingProject = null },
        )
    }

    asks.renamingSession?.let { (host, target) ->
        var renameText by remember(target.id) { mutableStateOf(target.displayTitle) }
        AlertDialog(
            onDismissRequest = { asks.renamingSession = null },
            containerColor = colors.card,
            title = { Text(KettuStrings.t("Rename session"), style = KettuType.navTitle, color = colors.ink) },
            text = {
                KettuDialogTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    placeholder = KettuStrings.t("Session name"),
                    singleLine = true,
                )
            },
            dismissButton = {
                TextButton(onClick = { asks.renamingSession = null }) {
                    Text(KettuStrings.t("Cancel"), color = colors.ink2)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        host.renameSession(target.id, renameText)
                        asks.renamingSession = null
                    },
                ) {
                    Text(KettuStrings.t("Save"), color = colors.control)
                }
            },
        )
    }

    asks.deletingSession?.let { (host, target) ->
        AlertDialog(
            onDismissRequest = { asks.deletingSession = null },
            containerColor = colors.card,
            title = { Text(KettuStrings.t("Delete session?"), style = KettuType.navTitle, color = colors.ink) },
            text = {
                Text(
                    text = KettuStrings.tf("This permanently deletes \"%@\".", target.displayTitle),
                    style = KettuType.body,
                    color = colors.ink2,
                )
            },
            dismissButton = {
                TextButton(onClick = { asks.deletingSession = null }) {
                    Text(KettuStrings.t("Cancel"), color = colors.ink2)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val sid = target.id
                        asks.deletingSession = null
                        if (dustCoordinator != null) {
                            dustCoordinator.deleteSession(host, sid, context)
                        } else {
                            host.deleteSession(sid)
                        }
                    },
                ) {
                    Text(KettuStrings.t("Delete"), color = colors.danger)
                }
            },
        )
    }

    asks.deletingTask?.let { (host, target) ->
        AlertDialog(
            onDismissRequest = { asks.deletingTask = null },
            containerColor = colors.card,
            title = { Text(KettuStrings.t("Delete task?"), style = KettuType.navTitle, color = colors.ink) },
            text = {
                Text(
                    text = KettuStrings.tf("This permanently deletes \"%@\".", target.title),
                    style = KettuType.body,
                    color = colors.ink2,
                )
            },
            dismissButton = {
                TextButton(onClick = { asks.deletingTask = null }) {
                    Text(KettuStrings.t("Cancel"), color = colors.ink2)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val tid = target.id
                        asks.deletingTask = null
                        if (dustCoordinator != null) {
                            dustCoordinator.deleteTask(host, tid, context)
                        } else {
                            host.deleteTask(tid)
                        }
                    },
                ) {
                    Text(KettuStrings.t("Delete"), color = colors.danger)
                }
            },
        )
    }
}
