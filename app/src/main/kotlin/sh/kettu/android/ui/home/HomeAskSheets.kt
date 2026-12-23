package sh.kettu.android.ui.home

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.ui.common.KeptPart
import sh.kettu.android.ui.common.LocalDustCoordinator
import sh.kettu.android.ui.common.collectSliceAsState
import sh.kettu.android.ui.projects.EditProjectSheet
import sh.kettu.android.ui.projects.ImportSessionsSheet
import sh.kettu.android.ui.projects.ProjectFolderBrowserSheet
import sh.kettu.android.ui.projects.ProjectRemovalDialog
import sh.kettu.kit.client.addProject

/** The questions and sheets the rows of a list open. */
@Composable
internal fun HomeAskSheets(app: AppModel, asks: HomeAsks) {
    val context = LocalContext.current
    val dustCoordinator = LocalDustCoordinator.current

    KeptPart("edit-project", open = asks.editingProject != null) {
        asks.editingProject?.let { (host, project) ->
            EditProjectSheet(
                host = host,
                project = project,
                onDismiss = { asks.editingProject = null },
            )
        }
    }

    KeptPart("open-project", open = asks.openingProjectOn != null) {
        asks.openingProjectOn?.let { host ->
            val name by host.state.collectSliceAsState { it.name }
            ProjectFolderBrowserSheet(
                host = host,
                note = KettuStrings.tf(
                    "The project stays on %@ and is not copied to this %@; the agent reads and writes it there.",
                    name,
                    Build.MODEL,
                ),
                onDismiss = { asks.openingProjectOn = null },
                onChoose = { path -> host.client.addProject(path) },
            )
        }
    }

    KeptPart("import-sessions", open = asks.importingInto != null) {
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
    }

    asks.archivingProject?.let { (host, project) ->
        ArchiveProjectConfirmDialog(
            app = app,
            host = host,
            project = project,
            onDismiss = { asks.archivingProject = null },
        )
    }

    ArchiveSheet(ask = asks.archivingSession, app = app, onDismiss = { asks.archivingSession = null })

    asks.removingProject?.let { (host, project) ->
        ProjectRemovalDialog(
            host = host,
            project = project,
            onDismiss = { asks.removingProject = null },
        )
    }

    KeptPart("rename", open = asks.renamingSession != null) {
        asks.renamingSession?.let { (host, target) ->
            RenameSessionDialog(
                id = "${host.id}/${target.id}",
                title = target.title,
                onRename = {
                    asks.renamingSession = null
                    host.renameSession(target.id, it)
                },
                onDismiss = { asks.renamingSession = null },
            )
        }
    }

    asks.deletingSession?.let { (host, target) ->
        DeleteSessionDialog(
            title = target.displayTitle,
            computer = host.state.value.name,
            onDelete = {
                asks.deletingSession = null
                if (dustCoordinator != null) dustCoordinator.deleteSession(host, target.id, context) else host.deleteSession(target.id)
            },
            onDismiss = { asks.deletingSession = null },
        )
    }

    asks.deletingTask?.let { (host, target) ->
        DeleteTaskDialog(
            task = target,
            onDelete = {
                asks.deletingTask = null
                if (dustCoordinator != null) dustCoordinator.deleteTask(host, target.id, context) else host.deleteTask(target.id)
            },
            onDismiss = { asks.deletingTask = null },
        )
    }
}
