package sh.kettu.android.ui.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import sh.kettu.android.app.AppModel
import sh.kettu.android.app.KettuStrings
import sh.kettu.android.ui.common.LocalDustCoordinator
import sh.kettu.android.ui.projects.EditProjectSheet
import sh.kettu.android.ui.projects.ImportSessionsSheet
import sh.kettu.android.ui.projects.ProjectRemovalDialog

/** The questions and sheets the rows of a list open. */
@Composable
internal fun HomeAskSheets(app: AppModel, asks: HomeAsks) {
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

    ArchiveSheet(ask = asks.archivingSession, app = app, onDismiss = { asks.archivingSession = null })

    asks.removingProject?.let { (host, project) ->
        ProjectRemovalDialog(
            host = host,
            project = project,
            onDismiss = { asks.removingProject = null },
        )
    }

    asks.renamingSession?.let { (host, target) ->
        RenameSessionDialog(
            title = target.title,
            onRename = {
                asks.renamingSession = null
                host.renameSession(target.id, it)
            },
            onDismiss = { asks.renamingSession = null },
        )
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
