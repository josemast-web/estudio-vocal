package local.estudiovocal

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

@Composable internal fun CleanupPanel(vm:Studio,close:()->Unit){
    val context=vm.library.context
    var preview by remember(vm.dir){mutableStateOf<CleanupPreview?>(null)}
    var result by remember(vm.dir){mutableStateOf<CleanupResult?>(null)}
    var error by remember(vm.dir){mutableStateOf(false)}
    var deleting by remember{mutableStateOf(false)}
    var refresh by remember{mutableIntStateOf(0)}
    val scope=rememberCoroutineScope()
    LaunchedEffect(vm.dir,refresh){
        error=false;preview=null
        try{snapshotFlow{vm.idle}.first{it};preview=vm.previewSpace()}
        catch(e:CancellationException){throw e}
        catch(e:Exception){error=true}
    }
    AlertDialog(onDismissRequest={if(!deleting)close()},title={Text(tr(R.string.space_title))},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(vm.song.name,color=Gold)
            Text(tr(R.string.space_detail))
            result?.let{r->
                Text(tr(R.string.space_result,r.deleted,Formatter.formatFileSize(context,r.bytes)))
                if(r.failed>0)Text(tr(R.string.space_failed,r.failed))
            }
            val checked=preview
            when {
                error->Text(tr(R.string.space_unreadable))
                deleting->Text(tr(R.string.space_working))
                checked==null->LinearProgressIndicator(Modifier.fillMaxWidth())
                checked.files.isEmpty()->Text(tr(R.string.space_empty))
                else->Text(tr(R.string.space_found,checked.files.size,Formatter.formatFileSize(context,checked.bytes)))
            }
        }},
        dismissButton={TextButton(onClick=close,enabled=!deleting){Text(tr(R.string.ui_cerrar))}},
        confirmButton={
            val checked=preview
            if(error)TextButton(onClick={refresh++}){Text(tr(R.string.space_retry))}
            else if(checked!=null&&checked.files.isNotEmpty())TextButton(enabled=!deleting,onClick={
                if(!deleting){
                    deleting=true
                    scope.launch{
                        try{result=vm.freeSpace(checked);refresh++}
                        catch(e:CancellationException){throw e}
                        catch(e:Exception){error=true;preview=null}
                        finally{deleting=false}
                    }
                }
            }){Text(tr(R.string.space_confirm))}
        })
}
