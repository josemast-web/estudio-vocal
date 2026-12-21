package local.estudiovocal

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*
import kotlin.random.Random

internal fun Instrumentation.checkGuideProtection(){
    val app=targetContext.applicationContext as VocalApp
    val log=StringBuilder()
    val folder=File(app.cacheDir,"guide-"+uuid()).apply{mkdirs()}
    val samples=RATE*9
    fun wave(samples:IntArray):File{
        val b=ByteBuffer.allocate(44+samples.size*2).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36+samples.size*2).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(RATE).putInt(2*RATE).putShort(2).putShort(16).put("data".toByteArray()).putInt(samples.size*2)
        samples.forEach{b.putShort(it.toShort())}
        return File(folder,uuid()+".wav").apply{writeBytes(b.array())}
    }
    fun read(f:File):IntArray{
        val b=ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        return IntArray((b.capacity()-44)/2){b.getShort(44+it*2).toInt()}
    }
    fun main(task:()->Unit){
        var failure:Throwable?=null
        runOnMainSync{runCatching(task).onFailure{failure=it}}
        failure?.let{throw it}
    }
    fun waitUntil(vm:Studio,ready:()->Boolean){
        val deadline=SystemClock.elapsedRealtime()+20000
        while(!ready()&&SystemClock.elapsedRealtime()<deadline)SystemClock.sleep(80)
        check(ready()){"Estado inesperado. ${vm.busy} / ${vm.message} / ${vm.guideWarning}"}
    }
    try{
        check(app.packageName.endsWith(".prueba"))
        check(isSpeaker(2)&&isSpeaker(24)&&!isSpeaker(3)&&!isSpeaker(8))
        check(guideVolume(100,true,false)==30&&guideVolume(20,true,false)==20&&guideVolume(85,false,false)==85&&guideVolume(70,true,true)==0)
        check(!Song(click=false).hasGuide(false)&&Song().hasGuide(false)&&Song(click=false).hasGuide(true))
        check(stableCalibration(listOf(17.0,19.0,18.0,19.0,300.0),false)==CalibrationResult(-19,4,2))
        check(runCatching{stableCalibration(listOf(0.0,34.0,119.0,157.0,211.0),false)}.isFailure)
        check(stableCalibration(listOf(11.0,12.0,13.0,11.0,10.0,11.0,190.0,-200.0),true).accepted==6)
        log.appendLine("Rutas, guía independiente, silencio y calibración robusta OK")
        val rand=Random(2026)
        var prev=0
        val guide=IntArray(samples){prev=(prev*0.72+rand.nextInt(-7600,7600)).toInt();prev}
        val inFile=wave(guide)
        val clip=Clip(track=0,file=inFile.name,at=0,offset=0,length=samples.toLong())
        val song=Song(clips=listOf(clip),click=false)
        val lib=app.library
        lib.prepare(folder,song,false)
        val plan=GuidePlan(0,0,0,null,30,true)
        val voice=IntArray(samples){i->(1450*sin(2*PI*244*i/RATE+2*sin(i*.0007))+rand.nextInt(-480,480)).toInt()}
        val dirty=IntArray(samples){i->voice[i]+if(i>=705)(guide[i-672]*.19+guide[i-705]*.08).roundToInt() else 0}
        val mic=wave(dirty)
        val original=mic.readBytes()
        val cleaned=File(folder,uuid()+".wav")
        check(plan.inspect(mic,null,0)==1){"Falta la alerta para el retorno a 14 ms"}
        val start=SystemClock.elapsedRealtime()
        check(plan.inspect(mic,cleaned,0)==2){"No se generó la copia con menos eco"}
        val reduced=read(cleaned)
        check(reduced.size==dirty.size&&mic.readBytes().contentEquals(original))
        fun error(x:IntArray)=x.indices.sumOf{(x[it]-voice[it]).toDouble().pow(2)}
        val db=10*log10(error(dirty)/error(reduced))
        log.appendLine("Retorno simulado de 14 ms y reflexión. Mejora de ${"%.2f".format(db)} dB frente a voz limpia. Procesamiento de 9 s en ${SystemClock.elapsedRealtime()-start} ms. WAV original intacto.")
        check(db>5)
        check(plan.inspect(wave(voice),null,0)==0)
        check(plan.inspect(wave(IntArray(samples)),null,0)==0)
        check(plan.inspect(wave(IntArray(3200)),null,0)==0)
        log.appendLine("Voz independiente, silencio y toma demasiado corta sin falsos positivos")
        val target=File(folder,"mezcla.wav")
        lib.prepare(folder,song,false);Native.exportMix(target.path,samples.toLong(),false,1)
        check(abs(read(target)[2000]-.70710678*guide[2000])<2)
        val click=Song(meter=6,bpm=55,click=true)
        lib.prepare(folder,click,true)
        Native.exportMix(target.path,samples.toLong(),false,1)
        val beats=read(target)
        val echo=wave(IntArray(samples){i->if(i>=672)beats[i-672]/4 else 0})
        val clickResult=plan.inspect(echo,cleaned,0)
        log.appendLine("Click de 6/8 a 55 BPM con retorno de 14 ms. Resultado $clickResult")
        check(clickResult==2)
        lib.prepare(folder,click,false)
        Native.exportMix(target.path,samples.toLong(),false,1)
        check(read(target).all{it==0})
        log.appendLine("La exportación conserva los niveles y excluye el click")
        val vm=app.studio
        HelpProgress.done(app,1)
        val activity=startActivitySync(Intent(app,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val previous=vm.dir
        val oldLevel=vm.guideLevel
        val oldMode=vm.reduceEcho
        main{vm.newSong("Prueba de retorno");vm.configureGuide(90,true);vm.start(true)}
        val temporary=vm.dir
        try{
            waitUntil(vm){vm.guideWarning.isNotEmpty()}
            check(!vm.recording&&vm.song.clips.isEmpty()&&!File(vm.dir,"captura.json").exists())
            main{vm.cancelRouteCheck();check(vm.idle);vm.start(true)}
            waitUntil(vm){vm.guideWarning.isNotEmpty()}
            main{vm.acceptGuide(false)}
            waitUntil(vm){vm.recording && vm.leadRemaining==0L}
            check(vm.takeLevel==30)
            SystemClock.sleep(1650)
            main{vm.stop()}
            waitUntil(vm){vm.idle}
            check(vm.song.clips.size==1)
            main{vm.select(1);vm.start(true)}
            waitUntil(vm){vm.guideWarning.isNotEmpty()}
            main{vm.acceptGuide(true)}
            waitUntil(vm){vm.recording && vm.leadRemaining==0L}
            check(vm.takeLevel==0)
            SystemClock.sleep(900)
            main{vm.stop()}
            waitUntil(vm){vm.idle}
            check(vm.song.clips.size==2&&vm.guideLevel==90)
            log.appendLine("Aviso previo, cancelar sin crear toma, servicio de captura, protección al 30 % y segunda toma sin guía OK")
        }finally{
            main{vm.cancelRouteCheck();vm.stop()}
            waitUntil(vm){vm.idle}
            main{vm.configureGuide(oldLevel,oldMode);vm.activate(previous);activity.finish()}
            if(temporary!=previous)app.library.deleteSession(temporary)
        }
        finish(Activity.RESULT_OK,Bundle().apply{putString("stream",log.toString()+"GUIDE_OK")})
    }catch(t:Throwable){
        finish(Activity.RESULT_CANCELED,Bundle().apply{putString("stream",log.toString()+t.stackTraceToString())})
    }finally{folder.deleteRecursively()}
}
