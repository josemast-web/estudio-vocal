package local.estudiovocal

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import java.io.ByteArrayOutputStream

internal fun Instrumentation.checkLoop(suite:String){
    val report=StringBuilder()
    fun ok(label:String,test:Boolean){check(test){label};report.appendLine(label)}
    fun main(block:()->Unit){
        var failure:Throwable?=null
        runOnMainSync{runCatching(block).onFailure{failure=it}}
        failure?.let{throw it}
    }
    try{
        val app=targetContext.applicationContext as VocalApp
        check(app.packageName.endsWith(".prueba"))
        val vm=app.studio
        if(suite=="loopRestart"){
            main{
                ok("La sesión y sus pasadas reaparecen en un proceso nuevo",vm.song.name=="Verificación de bucle" && vm.song.clips.single().passes!=null)
                ok("Deshacer y Rehacer se restauran a la vez",vm.canUndo&&vm.canRedo)
                val original=vm.song.clips.single()
                vm.undo(true)
                ok("Rehacer elige otra pasada",vm.song.clips.single().passes!!.picked!=original.passes!!.picked)
                vm.undo()
                ok("Deshacer recupera la ventana de audio anterior",vm.song.clips.single()==original)
                val bytes=ByteArrayOutputStream()
                vm.library.backup(vm.dir,vm.song,bytes)
                val dir=vm.library.restore(bytes.toByteArray().inputStream())
                ok("El ZIP conserva las pasadas y las marcas A–B",vm.library.load(dir)==vm.song)
                val saved=vm.dir
                val folder=vm.library.create(Song(name="Captura interrumpida",loop=vm.song.loop))
                val wav=uuid()+".wav"
                java.io.File(saved,original.passes!!.file).copyTo(java.io.File(folder,wav))
                vm.library.atomic(java.io.File(folder,"captura.json"),org.json.JSONObject().put("at",vm.song.loop.a)
                    .put("file",wav).put("track",1).put("loop",vm.song.loop.json()).toString())
                vm.activate(folder)
                ok("Una captura interrumpida recupera las pasadas y se puede deshacer",vm.song.clips.single().passes!=null && vm.canUndo)
                vm.undo();vm.activate(folder)
                ok("La captura recuperada no se duplica al reabrir",vm.song.clips.isEmpty() && vm.canRedo)
                vm.projects().firstOrNull{it.second=="Prueba editor 1.2"}?.let{vm.activate(it.first)}
            }
        }else{
            val r=LoopRegion(48000,72001,true)
            val legacy=Song().json().put("version",2).apply{remove("loop")}
            ok("Sesión anterior sin bucle",!Song.read(legacy.toString()).loop.enabled)
            for(delay in listOf(-6000L,0L,1200L,30000L)){
                val c=loopTake(uuid()+".wav",0,r,100000,delay)!!
                val p=c.passes!!
                for(i in p.first..p.last){
                    val v=p.choose(c,i)
                    check(v.offset>=0 && v.offset+v.length<=p.total && v.at>=r.a && v.at+v.length<=r.b)
                }
            }
            ok("Pasadas completas y parciales con desfase positivo y negativo",true)
            val activity=startActivitySync(Intent(app,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            main{
                vm.newSong("Verificación de bucle")
                vm.change(vm.song.copy(loop=r,click=false))
                vm.setPreparation(false,0);vm.start(false)
            }
            SystemClock.sleep(1400)
            main{ok("Ensayo repite incluso más allá del final de la canción",vm.playing&&Native.status(0)>2*(r.b-r.a)&&vm.elapsed in 0 until r.b-r.a);vm.stop();vm.start(true)}
            val limit=SystemClock.elapsedRealtime()+15000
            while(!vm.recording&&SystemClock.elapsedRealtime()<limit)SystemClock.sleep(80)
            check(vm.recording)
            while(Native.status(0)<(r.b-r.a)*4.4&&SystemClock.elapsedRealtime()<limit)SystemClock.sleep(40)
            main{
                vm.stop()
                val c=vm.song.clips.single();val p=c.passes!!
                ok("El micrófono conserva varias vueltas en una sola pista",p.last-p.first>=2 && c.length==p.period)
                val other=p.choose(c,if(p.picked==p.first)p.last else p.first)
                vm.edit(other);ok("Solo la pasada elegida entra en la mezcla",vm.song.clips.single().offset==other.offset)
                vm.undo();ok("El historial contiene ambas direcciones antes del cierre",vm.canUndo&&vm.canRedo)
                activity.finish()
            }
        }
        finish(Activity.RESULT_OK,Bundle().apply{putString("stream",report.toString()+"LOOP_OK")})
    }catch(t:Throwable){finish(Activity.RESULT_CANCELED,Bundle().apply{putString("stream",report.toString()+t.stackTraceToString())})}
}
