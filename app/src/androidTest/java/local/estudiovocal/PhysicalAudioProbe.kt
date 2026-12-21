package local.estudiovocal

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import java.io.File

internal fun Instrumentation.checkPhysicalAudio(){
    val report=StringBuilder()
    var activity:Activity?=null
    var sample:File?=null
    val app=targetContext.applicationContext as VocalApp
    val vm=app.studio
    val original=vm.dir
    var session:File?=null
    var running=false
    val previousCount=vm.countIn
    val previousRoll=vm.preRoll
    val previousLevel=vm.guideLevel
    val previousEcho=vm.reduceEcho
    var ok=false
    fun main(block:()->Unit){
        var failure:Throwable?=null
        runOnMainSync{runCatching(block).onFailure{failure=it}}
        failure?.let{throw it}
    }
    fun until(timeout:Long,ready:()->Boolean){
        val deadline=SystemClock.elapsedRealtime()+timeout
        while(!ready() && SystemClock.elapsedRealtime()<deadline)SystemClock.sleep(60)
        check(ready()){vm.message}
    }
    try{
        check(app.packageName.endsWith(".prueba") && !Build.FINGERPRINT.contains("generic") && !Build.MODEL.startsWith("sdk"))
        activity=startActivitySync(Intent(app,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        main{
            vm.newSong("Verificación de micrófono")
            session=vm.dir
            check(session!=original)
            vm.change(vm.song.copy(click=false,meter=4,bpm=120))
            vm.setPreparation(true,0)
            vm.configureGuide(25,false)
            vm.start(true)
        }
        until(12_000){vm.recording || vm.guideWarning.isNotEmpty()}
        main{if(vm.guideWarning.isNotEmpty())vm.acceptGuide(false)}
        until(12_000){vm.recording}
        check(vm.leadRemaining in 1L..2L*RATE && vm.takeLevel>0){"No se inició la cuenta con guía"}
        until(6000){vm.elapsed>=2L*RATE || !vm.recording}
        val captured=vm.elapsed
        main{check(vm.recording);vm.stop()}
        until(20_000){vm.idle}
        val clip=vm.song.clips.single()
        val wave=File(vm.dir,clip.file)
        val frames=checkWave(wave)
        val peak=peak(wave,clip)
        check(kotlin.math.abs(frames-captured)<RATE/2){"Duración inesperada tras la cuenta. WAV $frames, transporte $captured"}
        check(peak>0){"Entrada en silencio. Revisa el micrófono."}
        report.appendLine("Cuenta de 4 pulsos a 120 BPM excluida. WAV mono de $frames cuadros a 48 kHz, pico $peak.")
        main{vm.improveVoice()}
        until(30_000){vm.idle}
        val improved=vm.song.clips.single()
        check(improved.file!=clip.file && improved.dryFile==clip.file && checkWave(File(vm.dir,improved.file))==clip.length){vm.message}
        main{vm.undo();check(vm.song.clips.single()==clip)}
        report.appendLine("Mejora automática y restauración de la toma correctas.")
        val echo=File.createTempFile("fisica-",".wav",app.cacheDir);sample=echo
        vm.library.prepare(vm.dir,Song(meter=0,click=false),false,calibration=1)
        Native.start(0,echo.path)
        running=true
        val route=Routes(app){}.active()
        val limit=SystemClock.elapsedRealtime()+12_000
        while(Native.status(0)<4.6*RATE && Native.status(2)==0L && SystemClock.elapsedRealtime()<limit)SystemClock.sleep(50)
        check(Native.status(2)==0L && Native.status(0)>=4.6*RATE)
        val correction=Native.stop();running=false
        val ms=AcousticTest.measure(echo,correction)
        check(route!=null)
        report.appendLine("Calibración acústica real, ${route.label}: ajuste de $ms ms.")
        ok=true
    }catch(t:Throwable){
        report.appendLine(t.stackTraceToString())
    }finally{
        if(running)runCatching{Native.stop()}
        sample?.delete()
        main{vm.cancelRouteCheck();vm.stop()}
        until(30_000){vm.idle}
        main{
            vm.setPreparation(previousCount,previousRoll)
            vm.configureGuide(previousLevel,previousEcho)
            vm.activate(original)
            activity?.finish()
        }
        session?.takeIf{it!=original}?.let{check(vm.library.deleteSession(it))}
    }
    finish(if(ok)Activity.RESULT_OK else Activity.RESULT_CANCELED,Bundle().apply{
        putString("stream",report.toString()+if(ok)"HARDWARE_OK" else "HARDWARE_FAILED")
    })
}
