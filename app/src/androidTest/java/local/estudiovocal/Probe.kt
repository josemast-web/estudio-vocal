package local.estudiovocal

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import android.os.SystemClock
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

class Probe:Instrumentation(){
    private var suite=""
    override fun onCreate(arguments:Bundle?){super.onCreate(arguments);suite=arguments?.getString("suite").orEmpty();start()}
    override fun onStart(){
        if(suite=="export"){checkExport();return}
        if(suite=="guide"){checkGuideProtection();return}
        if(suite=="space"){checkCleanup();return}
        if(suite=="storage"){checkSessionStorage();return}
        if(suite=="hardware"){checkPhysicalAudio();return}
        if(suite.startsWith("loop")){checkLoop(suite);return}
        if(suite=="editor"){checkEditor();return}
        if(suite=="lector"){checkReader();return}
        val report=StringBuilder()
        try{
            val ctx=targetContext;val lib=Library(ctx);val dir=File(ctx.cacheDir,"prueba-vocal").apply{mkdirs()}
            val name=uuid()+".wav";val input=File(dir,name);val frames=RATE*2
            val header=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray()).putInt(36+frames*2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(2*RATE).putShort(2).putShort(16).put("data".toByteArray()).putInt(frames*2)
            input.outputStream().buffered().use{f->f.write(header.array());for(i in 0 until frames){val v=(sin(2*PI*222*i/RATE)*7800).roundToInt();f.write(v and 255);f.write((v shr 8) and 255)}}
            val clip=Clip(file=name,track=0,at=0,offset=0,length=frames.toLong())
            val s=Song(name="Prueba",clips=(0 until 5).map{clip.copy(id=uuid(),track=it,gain=160)},notes=listOf(Piano(0,0,0,true,4,2)),bpm=120)
            lib.save(dir,s);check(lib.load(dir)==s);check(checkWave(input)==frames.toLong());check(peak(input,clip) in 7700..7900)
            val zip=File(dir,"copia.zip");zip.outputStream().use{lib.backup(dir,s,it)};val copy=zip.inputStream().use{lib.restore(it)};check(lib.load(copy)==s);copy.deleteRecursively()
            report.appendLine("Sesión con cinco voces y piano, normalización y copia editable: OK")
            for(m in listOf(3,4,6)){
                val guide=Song(meter=m,bpm=120);lib.prepare(dir,guide,true);val click=File(dir,"click.wav")
                Native.exportMix(click.path,guide.frame(2),false,channels=1);val bytes=click.readBytes();val ticks=guide.beats*2
                for(t in 0 until ticks){val frame=(t*guide.beatFrames).roundToInt();val k=44+2*(frame+4);check(bytes[k]!=0.toByte()||bytes[k+1]!=0.toByte())}
            };report.appendLine("Click 3/4, 4/4 y 6/8: OK")
            for(mode in listOf(0,1,2)){
                val output=File(dir,"fx"+mode+".wav")
                Native.effect(input.path,output.path,0,frames.toLong(),if(mode==0)0 else 1,0,false,if(mode==2)2 else 0,.75f,0,longArrayOf())
                check(checkWave(output)==frames.toLong());val fileBytes=output.readBytes()
                val b=ByteBuffer.wrap(fileBytes).order(ByteOrder.LITTLE_ENDIAN)
                var crossings=0;var prev=0
                for(i in RATE/2 until RATE*3/2){val v=b.getShort(44+i*2).toInt();if(prev<=0&&v>0)crossings++;prev=v}
                if(mode==2)check(crossings in 250..300){"Armonía medida = $crossings Hz"}
                if(mode==1)check(crossings in 215..225){"Afinación medida = $crossings Hz"}
                report.appendLine("Efecto $mode longitud exacta, frecuencia medida $crossings Hz")
            }
            lib.prepare(dir,s,false);Native.exportMix(File(dir,"salida.wav").path,frames.toLong(),false);Native.exportMix(File(dir,"salida.mp3").path,frames.toLong(),true)
            check(File(dir,"salida.mp3").length() in 63500..67200);report.appendLine("Mezcla WAV y MP3 CBR 256: OK")
            check(Song.read(s.json().apply{put("version",1);remove("mix");remove("base")}.toString())==s)
            val overload=s.copy(clips=s.clips.map{it.copy(gain=4000)},notes=emptyList());lib.prepare(dir,overload,false)
            val loud=File(dir,"limiter.wav");Native.exportMix(loud.path,frames.toLong(),false)
            val lb=ByteBuffer.wrap(loud.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            var maximum=0;for(j in 0 until frames*2)maximum=max(maximum,abs(lb.getShort(44+j*2).toInt()))
            check(maximum in 28600..29205){"Pico limitado: $maximum"};report.appendLine("5 voces a nivel alto: pico PCM $maximum")
            lib.prepare(dir,Song(clips=listOf(clip),mix=MixSettings(pan=List(8){-100})),false)
            val stereo=File(dir,uuid()+".wav");Native.exportMix(stereo.path,frames.toLong(),false)
            val sb=ByteBuffer.wrap(stereo.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            check((0 until frames).all{sb.getShort(46+it*4).toInt()==0}&&sb.getShort(44+100*4).toInt()!=0)
            val imported=File(dir,uuid()+".wav");val importedFrames=AudioImport.decode(ctx,android.net.Uri.fromFile(stereo),imported)
            check(importedFrames==frames.toLong()&&checkWave(imported,2)==importedFrames)
            val backing=Song(base=BaseTrack(imported.name,importedFrames,"Instrumental"),mix=MixSettings(baseExport=false))
            check(backing.duration(-1,true)==0L&&backing.end==importedFrames)
            val archive=File(dir,"base.zip");archive.outputStream().use{lib.backup(dir,backing,it)};val restored=archive.inputStream().use{lib.restore(it)}
            check(lib.load(restored)==backing);restored.deleteRecursively()
            lib.prepare(dir,backing,false);val bass=File(dir,"base-estereo.wav");Native.exportMix(bass.path,importedFrames,false)
            val checkBase=ByteBuffer.wrap(bass.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            check(checkBase.getShort(444)!=0.toShort()&&checkBase.getShort(446)==0.toShort())
            report.appendLine("Paneo, WAV estéreo importado, base solo guía y copia ZIP: OK")
            val impulse=File(dir,"transitorio.wav");input.copyTo(impulse,true)
            java.io.RandomAccessFile(impulse,"rw").use{it.seek(44+4321*2L);it.writeShort(java.lang.Short.reverseBytes(32760.toShort()).toInt())}
            check(WavePeaks.view(impulse,0,frames.toLong(),1).maxOf{it.second}>.99f)
            val cleaned=File(dir,"mejora.wav")
            val cleanGain=Native.autoVoice(impulse.path,cleaned.path,17,frames-17L)
            check(checkWave(cleaned)==frames-17L && cleanGain in 1..32000)
            check(peak(cleaned,clip.copy(length=frames-17L))<15000)
            check(peak(impulse,clip)==32760)
            val levels=(0..4).map{t->
                lib.prepare(dir,Song(clips=listOf(clip.copy(track=t))),false)
                val stem=File(dir,"stem-$t.wav")
                Native.exportMix(stem.path,frames.toLong(),false,channels=1)
                peak(stem,clip)
            }
            check(levels.first()>0 && levels.drop(1).all{abs(it-levels.first()*.8)<2})
            report.appendLine("Mejora automática conserva el original y la duración. Voces 2 a 5 al 80 % en WAV.")
            val delayed=File(dir,"calibracion.wav");val d=RATE*5;val h=header.array().clone()
            ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN).putInt(4,36+2*d).putInt(40,2*d)
            delayed.outputStream().buffered().use{f->f.write(h);val pulse=IntArray(d)
                for(p in AcousticTest.pulses)for(j in 0 until 960){val t=j.toDouble()/RATE;pulse[p+4080+j]=(4000*sin(2*PI*(500*t+25000*t*t))*sin(PI*j/960)).roundToInt()}
                for(v in pulse){f.write(v);f.write(v shr 8)}}
            check(abs(AcousticTest.measure(delayed,960)+105)<=1)
            val fx2=File(dir,"rn02.wav");Native.effect(input.path,fx2.path,0,frames.toLong(),2,0,false,0,.5f,0,longArrayOf());check(checkWave(fx2)==frames.toLong())
            lib.prepare(dir,s.copy(mix=MixSettings(preset=List(8){if(it<5)2 else 0},send=List(8){if(it<5)20 else 0})),false)
            val mastered=File(dir,"streaming.mp3");Native.exportMix(mastered.path,frames.toLong(),true,2,256,true)
            val decoded=File(dir,"decoded.wav");AudioImport.decode(ctx,android.net.Uri.fromFile(mastered),decoded)
            val truePeak=Native.filePeak(decoded.path);check(truePeak>0)
            report.appendLine("Caché de picos, desfase residual de 105 ms, RNNoise 0.2, compresor y reverb: OK")
            report.appendLine("MP3 estéreo 256 kb/s streaming; pico decodificado "+20*log10(truePeak)+" dBTP")
            for(br in listOf(128,160,192)){val ch=if(br==192)2 else 1;Native.exportMix(File(dir,"perfil"+br+".mp3").path,frames.toLong(),true,ch,br)}
            if(suite=="motor"){
                finish(Activity.RESULT_OK,Bundle().apply{putString("stream",report.toString()+"PRUEBAS_OK")})
                return
            }
            lib.prepare(dir,Song(meter=0,click=false),false)
            try{Native.start(0,"/dev/null");SystemClock.sleep(1500);val position=Native.status(0);val fault=Native.status(2);check(position>RATE&&fault==0L){"Transporte: frames=$position, fallo=$fault"};report.appendLine("Entrada y salida Oboe activas durante 1,5 s: OK ($position cuadros)")}
            finally{Native.stop()}
            val sung=File(ctx.cacheDir,"ensayo-canto.wav")
            if(sung.isFile){val count=checkWave(sung)
                for(m in listOf(0,2)){val t=SystemClock.elapsedRealtime()
                    Native.effect(sung.path,File(dir,"canto-"+m+".wav").path,0,count,m,0,false,0,.65f,0,longArrayOf())
                    report.appendLine("VocalSet, RNNoise modo "+m+", "+count+" cuadros: "+(SystemClock.elapsedRealtime()-t)+" ms")}
            }
            val echo=File(ctx.cacheDir,"bucle-acustico.wav")
            lib.prepare(dir,Song(meter=0,click=false),false,calibration=1)
            try{
                Native.start(0,echo.path)
                val route=Routes(ctx){}.active()
                SystemClock.sleep(4700)
                val adjustment=Native.stop()
                val measurement=runCatching{AcousticTest.measure(echo,adjustment).toString()+" ms"}.getOrElse{it.message.orEmpty()}
                report.appendLine("Bucle físico ("+(route?.label?:"ruta desconocida")+"): "+measurement)
            }finally{Native.stop();echo.delete()}
            finish(Activity.RESULT_OK,Bundle().apply{putString("stream",report.toString()+"PRUEBAS_OK")})
        }catch(t:Throwable){finish(Activity.RESULT_CANCELED,Bundle().apply{putString("stream",report.toString()+t.stackTraceToString())})}
    }
}
