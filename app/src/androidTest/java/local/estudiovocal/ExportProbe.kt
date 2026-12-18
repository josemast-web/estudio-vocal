package local.estudiovocal

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import java.io.File
import kotlin.math.abs

internal fun Instrumentation.checkExport(){
    val report=StringBuilder()
    fun verify(name:String,result:Boolean){
        check(result){name}
        report.appendLine(name)
    }
    try{
        val ctx=targetContext
        check(ctx.packageName.endsWith(".prueba"))
        val vm=(ctx.applicationContext as VocalApp).studio
        val empty=Song()
        val audio=ExportSpec(ExportFormat.MP3)
        val project=ExportSpec(ExportFormat.PROJECT,5)
        verify("Sesión vacía solo admite ZIP",audio.problem(empty)!=null && project.problem(empty)==null)
        val old=Piano(0,0,1,false,4,2)
        val loaded=Song.read(empty.copy(notes=listOf(old)).json())
        verify("Una nota antigua conserva su sonido",loaded.notes.single()==old && loaded.pitches(old)==listOf(62))
        verify("Acordes de C",(0..6).map{empty.chordName(it)}==listOf("C","Dm","Em","F","G","Am","Bdim"))
        val minor=empty.copy(root=9,minor=true)
        verify("Acordes de Am",(0..6).map{minor.chordName(it)}==listOf("Am","Bdim","C","Dm","Em","F","G"))
        verify("Enarmonía",empty.copy(root=6).chordName(6)=="E#dim" && empty.copy(root=5).chordName(3)=="Bb")
        for(mode in listOf(false,true))for(root in 0..11){
            val key=empty.copy(root=root,minor=mode)
            val names=(0..6).map{key.noteName(it)}
            check(names.map{it.first()}.distinct().size==7)
            check(key.keySymbol==key.chordName(0))
            names.forEachIndexed{d,n->
                val base=listOf(0,2,4,5,7,9,11)["CDEFGAB".indexOf(n.first())]
                val accidental=when(n.drop(1)){"#"->1;"b"->-1;else->0}
                check((base+accidental+12)%12==key.midi(d,4)%12)
            }
        }
        report.appendLine("Cifrado de las 24 tonalidades y sus 168 grados comprobado")
        val lead=Clip(file=uuid()+".wav",track=0,at=1000,offset=0,length=1000)
        val occupied=listOf(lead,lead.copy(track=1,at=999),lead.copy(track=2,at=2000),lead.copy(track=4,at=1999))
        verify("Armonía solo ofrece pistas libres durante la toma",empty.copy(clips=occupied).freeVoiceTracks(lead)==listOf(2,3))
        verify("Cuatro voces de apoyo y una principal",empty.copy(clips=listOf(lead)).freeVoiceTracks(lead).size==harmonySteps.size)
        runOnMainSync{
            vm.newSong("Cielo de abril")
            vm.select(5)
            for((bar,degree) in listOf(0,4,5,3).withIndex())vm.placeChord(bar,0,degree,4,4)
            vm.cursor=vm.song.frame(2)
        }
        val song=vm.song
        verify("Solo tríadas en el editor",song.notes.size==4 && song.notes.all{it.chord && song.pitches(it).size==3})
        verify("El ZIP ignora la selección de pista",project.outputTrack==-1 && project.fileName(song)==song.name+".vocal.zip")
        verify("Piano individual",audio.copy(stem=5).fileName(song)==song.name+" - Piano.mp3" && audio.tracks(song)==listOf(5))
        verify("Compás libre y pistas silenciadas",audio.problem(song.copy(meter=0))!=null &&
            audio.problem(song.copy(muted=List(6){true}))!=null && audio.problem(song.copy(mix=MixSettings(master=0)))!=null)
        val base=empty.copy(base=BaseTrack(uuid()+".wav",48000,"Base"),mix=MixSettings(baseExport=false))
        verify("Base excluida de la mezcla, disponible por separado",audio.problem(base)!=null && audio.copy(stem=7).problem(base)==null)
        val short=song.copy(notes=song.notes.take(1))
        for(format in listOf(ExportFormat.WAV,ExportFormat.MP3)){
            for(ch in 1..2){
                val spec=ExportSpec(format,5,ExportOptions(ch,if(ch==1)160 else 256))
                val frames=spec.duration(short)
                val out=File.createTempFile("export-","."+format.extension,ctx.cacheDir)
                try{
                    vm.library.prepare(vm.dir,short,false,5,export=true)
                    Native.exportMix(out.path,frames,format==ExportFormat.MP3,ch,spec.options.bitrate)
                    val expected=spec.bytes(frames)!!
                    verify("$format $ch canales, "+out.length()+" bytes",out.length()>44 &&
                        abs(out.length()-expected)<=(if(format==ExportFormat.MP3)4096L else 0L))
                    if(format==ExportFormat.WAV)verify("Hay señal en el WAV",out.readBytes().drop(44).any{it.toInt()!=0})
                }finally{out.delete()}
            }
        }
        val archive=File.createTempFile("export-",".vocal.zip",ctx.cacheDir)
        try{
            archive.outputStream().use{vm.library.backup(vm.dir,song,it)}
            val copy=archive.inputStream().use{vm.library.restore(it)}
            verify("Recuperación de los acordes del ZIP",vm.library.load(copy)==song)
        }finally{archive.delete()}
        finish(Activity.RESULT_OK,Bundle().apply{putString("stream",report.toString()+"EXPORT_OK")})
    }catch(t:Throwable){finish(Activity.RESULT_CANCELED,Bundle().apply{putString("stream",report.toString()+t.stackTraceToString())})}
}
