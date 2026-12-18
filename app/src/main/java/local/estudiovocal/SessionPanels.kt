package local.estudiovocal

import android.text.format.DateUtils
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable

@Composable internal fun DeleteSessionPanel(vm:Studio,close:()->Unit){
    val sessions=remember(vm.dir){vm.projects(includeUnreadable=true)}
    var selected by rememberSaveable{mutableStateOf<String?>(null)}
    val target=sessions.firstOrNull{it.first.name==selected}
    if(target==null){
        DialogPanel(tr(R.string.session_delete_title),close){
            Text(tr(R.string.session_delete_choose))
            sessions.forEach{(folder,name)->
                val date=DateUtils.formatDateTime(vm.library.context,java.io.File(folder,"sesion.json").lastModified(),
                    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR)
                val label=if(folder==vm.dir)tr(R.string.session_current,name,date) else "$name · $date"
                Action(label,{selected=folder.name},vm.idle)
            }
        }
    }else{
        AlertDialog(
            onDismissRequest={selected=null},
            title={Text(tr(R.string.session_delete_title))},
            text={Text(tr(R.string.session_delete_confirm,target.second))},
            dismissButton={TextButton(onClick={selected=null}){Text(tr(R.string.session_delete_cancel))}},
            confirmButton={TextButton(enabled=vm.idle,onClick={close();vm.deleteProject(target.first)},
                colors=ButtonDefaults.textButtonColors(contentColor=Coral)){Text(tr(R.string.session_delete_action))}}
        )
    }
}

@Composable internal fun BackupPanel(vm:Studio,backups:AutomaticBackups,choose:()->Unit,close:()->Unit){
    val state by backups.status.collectAsState()
    fun schedule(action:()->Unit){
        runCatching(action).onFailure{vm.say(tr(R.string.backup_schedule_error))}
    }
    DialogPanel(tr(R.string.backup_title),close){
        Text(tr(R.string.backup_detail))
        Text(tr(R.string.backup_location_hint))
        if(state.folder!=null){
            Text(tr(R.string.backup_folder,state.label),color=Gold)
            Text(tr(if(state.enabled)R.string.backup_enabled else R.string.backup_disabled))
            if(state.lastSuccess!=0L){
                val date=DateUtils.formatDateTime(vm.library.context,state.lastSuccess,
                    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_YEAR)
                Text(tr(R.string.backup_last,date))
            }
            if(state.failed)Text(tr(R.string.backup_failed),color=Coral)
            if(state.running){LinearProgressIndicator();Text(tr(R.string.backup_writing))}
        }
        Action(tr(if(state.folder==null)R.string.backup_choose else R.string.backup_change),choose)
        if(state.folder!=null){
            if(state.enabled)Action(tr(R.string.backup_now),{schedule(backups::copyNow)},!state.running)
            Action(tr(if(state.enabled)R.string.backup_disable else R.string.backup_enable),{schedule{backups.enable(!state.enabled)}})
        }
    }
}
