package local.estudiovocal

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal data class BackupStatus(
    val folder:Uri?,val label:String,val enabled:Boolean,val lastSuccess:Long,val failed:Boolean,val running:Boolean=false
)

internal class AutomaticBackups(private val app:VocalApp){
    private val prefs=app.getSharedPreferences("copias",0)
    private val scheduler=app.getSystemService(JobScheduler::class.java)
    private val resolver=app.contentResolver
    private val mutex=Mutex()
    private val permission=Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    private val service=ComponentName(app,BackupService::class.java)
    private val changes=MutableStateFlow(readStatus())
    val status=changes.asStateFlow()

    private fun readStatus(running:Boolean=false)=BackupStatus(
        prefs.getString("tree",null)?.let(Uri::parse),prefs.getString("label","").orEmpty(),
        prefs.getBoolean("enabled",false),prefs.getLong("last",0L),prefs.getBoolean("failed",false),running
    )

    fun ensureSchedule(){
        if(status.value.enabled && scheduler.getPendingJob(daily)==null)runCatching{scheduleDaily()}
    }

    fun folder(uri:Uri){
        val old=status.value.folder
        resolver.takePersistableUriPermission(uri,permission)
        try{
            val document=DocumentsContract.buildDocumentUriUsingTree(uri,DocumentsContract.getTreeDocumentId(uri))
            val label=resolver.query(document,arrayOf(Document.COLUMN_DISPLAY_NAME,Document.COLUMN_FLAGS),null,null,null)
                ?.use{
                    check(it.moveToFirst() && (it.getInt(1) and Document.FLAG_DIR_SUPPORTS_CREATE)!=0)
                    it.getString(0)
                }?:error("Sin acceso a la carpeta")
            synchronized(this){
                scheduleDaily()
                val edit=prefs.edit()
                if(old!=uri){
                    scheduler.cancel(once)
                    edit.clear()
                }
                edit.putString("tree",uri.toString()).putString("label",label).putBoolean("enabled",true).apply()
                changes.value=readStatus()
            }
        }catch(e:Exception){
            if(old!=uri)runCatching{resolver.releasePersistableUriPermission(uri,permission)}
            throw e
        }
        if(old!=null && old!=uri)runCatching{resolver.releasePersistableUriPermission(old,permission)}
        copyNow()
    }

    @Synchronized fun enable(enabled:Boolean){
        check(status.value.folder!=null)
        if(enabled)scheduleDaily()
        prefs.edit().putBoolean("enabled",enabled).apply()
        changes.value=readStatus()
        if(enabled)copyNow() else{
            scheduler.cancel(daily)
            scheduler.cancel(once)
        }
    }

    private fun scheduleDaily(){
        val job=JobInfo.Builder(daily,service).setPersisted(true)
            .setPeriodic(TimeUnit.DAYS.toMillis(1)).build()
        check(scheduler.schedule(job)==JobScheduler.RESULT_SUCCESS)
    }

    fun copyNow(){
        if(!status.value.enabled || scheduler.getPendingJob(once)!=null)return
        val job=JobInfo.Builder(once,service).setOverrideDeadline(0).build()
        check(scheduler.schedule(job)==JobScheduler.RESULT_SUCCESS)
    }

    suspend fun copySessions()=mutex.withLock{
        val tree=synchronized(this){
            val current=status.value
            if(!current.enabled || current.folder==null)return@withLock
            changes.value=current.copy(running=true)
            current.folder
        }
        var failed=false
        try{
            val parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
            resolver.query(parent,arrayOf(Document.COLUMN_DOCUMENT_ID),null,null,null)?.use{check(it.moveToFirst())}
                ?:error("Sin acceso a la carpeta")
            val library=app.library
            val coroutine=currentCoroutineContext()
            for(folder in library.sessionFolders()){
                coroutine.ensureActive()
                if(!isCurrent(tree))break
                try{
                    library.withArchive(folder){archive->
                        writeSession(tree,parent,folder.name,archive){coroutine.ensureActive()}
                    }
                }catch(e:CancellationException){throw e}
                catch(e:Exception){failed=true;Log.w("EstudioVocal","No se pudo copiar una sesión",e)}
            }
            synchronized(this){
                if(isCurrent(tree)){
                    val edit=prefs.edit().putBoolean("failed",failed)
                    if(!failed)edit.putLong("last",System.currentTimeMillis())
                    edit.apply()
                }
            }
        }catch(e:CancellationException){throw e}
        catch(e:Exception){
            Log.w("EstudioVocal","No se pudo abrir la carpeta de copias",e)
            synchronized(this){if(isCurrent(tree))prefs.edit().putBoolean("failed",true).apply()}
        }finally{
            synchronized(this){changes.value=readStatus()}
        }
    }

    private fun writeSession(tree:Uri,parent:Uri,id:String,archive:SessionArchive,checkCancelled:()->Unit){
        val key="archive:$id"
        val previous=prefs.getString(key,null)?.let(::JSONObject)
        val previousUri=previous?.getString("uri")?.let(Uri::parse)
        if(previousUri!=null && previous.getString("revision")==archive.revision && exists(previousUri))return
        val title=archive.name.replace(Regex("[^\\p{L}\\p{N} _-]"),"_").take(60).trim().ifEmpty{"Voice DAW"}
        val tempKey="pending:$id"
        prefs.getString(tempKey,null)?.let{runCatching{DocumentsContract.deleteDocument(resolver,Uri.parse(it))}}
        val temp=checkNotNull(DocumentsContract.createDocument(resolver,parent,"application/octet-stream",
            ".estudio-vocal-${id.take(8)}-${uuid().take(8)}.partial"))
        prefs.edit().putString(tempKey,temp.toString()).apply()
        var complete:Uri?=null
        try{
            checkNotNull(resolver.openOutputStream(temp,"wt")).use{archive.write(it,checkCancelled)}
            checkCancelled()
            val name="$title - ${id.take(8)} - ${System.currentTimeMillis()}.vocal.zip"
            complete=checkNotNull(DocumentsContract.renameDocument(resolver,temp,name))
            val saved=synchronized(this){
                if(!isCurrent(tree))false
                else {
                    check(prefs.edit().remove(tempKey).putString(key,JSONObject().put("uri",complete.toString())
                        .put("revision",archive.revision).toString()).commit())
                    true
                }
            }
            if(saved && previousUri!=null && previousUri!=complete)
                runCatching{DocumentsContract.deleteDocument(resolver,previousUri)}
        }finally{
            if(complete==null)runCatching{DocumentsContract.deleteDocument(resolver,temp)}
            synchronized(this){if(isCurrent(tree))prefs.edit().remove(tempKey).apply()}
        }
    }

    private fun isCurrent(tree:Uri)=status.value.enabled && status.value.folder==tree
    private fun exists(uri:Uri):Boolean=try{
        resolver.query(uri,arrayOf(Document.COLUMN_DOCUMENT_ID),null,null,null)?.use{it.moveToFirst()}==true
    }catch(e:java.io.FileNotFoundException){false}

    private companion object{
        const val daily=51
        const val once=52
    }
}

class BackupService:JobService(){
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val jobs=mutableMapOf<JobParameters,Job>()
    override fun onStartJob(params:JobParameters):Boolean{
        jobs[params]=scope.launch{
            withContext(Dispatchers.IO){(application as VocalApp).backups.copySessions()}
            jobs.remove(params)
            jobFinished(params,false)
        }
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean{
        jobs.remove(params)?.cancel()
        return true
    }
    override fun onDestroy(){scope.cancel();super.onDestroy()}
}
