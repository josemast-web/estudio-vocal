package local.estudiovocal

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import java.io.File
import org.json.JSONObject

internal fun Instrumentation.checkCleanup(){
    val log=StringBuilder()
    fun verify(label:String,condition:Boolean){check(condition){label};log.appendLine(label)}
    try{
        check(targetContext.packageName.endsWith(".prueba"))
        val library=Library(targetContext)
        val dir=library.create(Song(name="Limpieza de prueba"))
        val other=library.create(Song(name="Otra sesión de prueba"))
        fun wave()=File(dir,uuid()+".wav").apply{writeBytes(ByteArray(128))}
        fun peaks(f:File)=File(dir,f.name+".peaks").apply{writeBytes(ByteArray(16))}
        val wet=wave();val dry=wave();val pass=wave();val oldBase=wave();val future=wave();val activeBase=wave()
        val journal=wave();val unknown=File(dir,"ajena.wav").apply{writeText("propiedad externa")}
        val clip=Clip(file=wet.name,track=0,at=0,offset=0,length=480,dryFile=dry.name,passes=Passes(pass.name,480,960,0,1))
        val song=Song(clips=listOf(clip),base=BaseTrack(activeBase.name,48,"Base"))
        val undo=song.copy(base=BaseTrack(oldBase.name,48,"Anterior"))
        val redo=song.copy(clips=listOf(clip.copy(file=future.name)))
        library.saveState(dir,song,listOf(undo),listOf(redo))
        library.atomic(File(dir,"captura.json"),JSONObject().put("file",journal.name).toString())
        val retained=listOf(wet,dry,pass,oldBase,future,activeBase,journal)
        val indices=retained.map(::peaks)
        val rubbish=wave();val index=peaks(rubbish)
        val stale=File(dir,uuid()+".wav.peaks").apply{writeBytes(ByteArray(9))}
        val revived=wave()
        val neighbor=File(other,rubbish.name).apply{writeBytes(ByteArray(20))}
        val preview=library.previewCleanup(dir)
        verify("Vista previa exacta, incluidos índices huérfanos",preview.files.map{it.name}.toSet()==setOf(rubbish.name,index.name,stale.name,revived.name)&&preview.bytes==281L)
        val later=wave()
        library.saveState(dir,song,listOf(undo),listOf(redo.copy(base=BaseTrack(revived.name,48,"Recuperada"))))
        val result=library.releaseSpace(preview)
        verify("Resultado real de la limpieza",result==CleanupResult(3,153,0)&&listOf(rubbish,index,stale).none{it.exists()})
        verify("Protección de estados, originales, pasadas, bases y captura pendiente",(retained+indices+revived).all{it.isFile})
        verify("Protección de archivos nuevos, ajenos y otra sesión",listOf(later,unknown,neighbor).all{it.isFile})
        verify("Repetir la misma confirmación es seguro",library.releaseSpace(preview)==CleanupResult(0,0,0))
        val manifest=File(dir,"sesion.json");val good=manifest.readText()
        val next=library.previewCleanup(dir)
        val bad=JSONObject(good).also{it.getJSONArray("undo").put("ilegible")}
        library.atomic(manifest,bad.toString())
        verify("Historial ilegible impide cualquier borrado",runCatching{library.releaseSpace(next)}.isFailure&&later.isFile)
        library.atomic(manifest,good)
        val restored=library.savedState(dir)
        verify("Reabrir conserva los dos historiales",restored.second.single()==undo&&restored.third.single().base?.file==revived.name)
        verify("Archivos que salen del historial pasan a ser recuperables",run {
            library.saveState(dir,song,emptyList(),emptyList())
            val names=library.previewCleanup(dir).files.map{it.name}
            oldBase.name in names && future.name in names && pass.name !in names
        })
        finish(Activity.RESULT_OK,Bundle().apply{putString("stream",log.toString()+"SPACE_OK")})
    }catch(t:Throwable){finish(Activity.RESULT_CANCELED,Bundle().apply{putString("stream",log.toString()+t.stackTraceToString())})}
}
