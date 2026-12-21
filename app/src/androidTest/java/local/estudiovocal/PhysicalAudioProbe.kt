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
            vm.change(vm.song.copy(click=false,meter=0))
            vm.start(true)
        }
        until(12_000){vm.recording}
        SystemClock.sleep(1500)
        main{
            vm.stop()
            val clip=vm.song.clips.single()
            val wave=File(vm.dir,clip.file)
            val frames=checkWave(wave)
            val peak=peak(wave,clip)
            check(frames>=RATE && peak>0)
            report.appendLine("Grabación desde la actividad y el servicio: WAV mono de $frames cuadros a 48 kHz; pico $peak.")
        }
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
        finish(Activity.RESULT_OK,Bundle().apply{putString("stream",report.toString()+"HARDWARE_OK")})
    }catch(t:Throwable){
        finish(Activity.RESULT_CANCELED,Bundle().apply{putString("stream",report.toString()+t.stackTraceToString())})
    }finally{
        if(running)runCatching{Native.stop()}
        main{vm.stop();vm.activate(original);activity?.finish()}
        session?.takeIf{it!=original}?.let(vm.library::deleteSession)
        sample?.delete()
    }
}
