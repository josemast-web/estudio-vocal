package local.estudiovocal

import android.util.AtomicFile
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import org.json.JSONObject

private val audioName=Regex("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.wav")
internal data class UnusedFile(val name:String,val bytes:Long,val modified:Long)
internal data class CleanupPreview(val folder:File,val files:List<UnusedFile>){
    val bytes get()=files.sumOf{it.bytes}
}
internal data class CleanupResult(val deleted:Int,val bytes:Long,val failed:Int)

internal fun Library.previewCleanup(dir:File):CleanupPreview=synchronized(this){
    require(dir.parentFile==root && dir.canonicalFile.parentFile==root.canonicalFile &&
        !Files.isSymbolicLink(dir.toPath()) && dir.isDirectory)
    val manifest=JSONObject(AtomicFile(File(dir,"sesion.json")).readFully().toString(Charsets.UTF_8))
    val keep=mutableSetOf<String>()
    fun protect(state:JSONObject){
        if(!state.isNull("base"))state.getJSONObject("base")
        val clips=state.getJSONArray("clips")
        for(i in 0 until clips.length()){
            val clip=clips.getJSONArray(i)
            if(!clip.isNull(12))clip.getJSONArray(12)
        }
        keep.addAll(Song.read(state).audioFiles())
    }
    protect(manifest)
    for(key in listOf("undo","redo"))if(manifest.has(key)){
        val states=manifest.getJSONArray(key)
        for(i in 0 until states.length())protect(states.getJSONObject(i))
    }
    // A journal can survive a process death before its take reaches the manifest.
    for(name in listOf("captura.json","captura.json.bak","captura.json.new")){
        val journal=File(dir,name)
        if(journal.exists()){
            val pending=JSONObject(journal.readText()).getString("file")
            require(audioName.matches(pending))
            keep.add(pending)
        }
    }
    val entries=dir.listFiles()?:throw java.io.IOException()
    val files=entries.mapNotNull{f->
        val owner=f.name.removeSuffix(".peaks")
        if(owner in keep || !audioName.matches(owner) || !Files.isRegularFile(f.toPath(),LinkOption.NOFOLLOW_LINKS))null
        else UnusedFile(f.name,f.length(),f.lastModified())
    }
    CleanupPreview(dir,files)
}

internal fun Library.releaseSpace(preview:CleanupPreview):CleanupResult=keepAudioFiles{synchronized(this){
    // Peak indices can finish in the background after the corresponding edit.
    synchronized(WavePeaks){
        val reviewed=preview.files.toHashSet()
        val current=previewCleanup(preview.folder)
        var deleted=0;var bytes=0L;var failed=0
        for(entry in current.files)if(entry in reviewed){
            if(File(current.folder,entry.name).delete()){deleted++;bytes+=entry.bytes}else failed++
        }
        CleanupResult(deleted,bytes,failed)
    }
}}
