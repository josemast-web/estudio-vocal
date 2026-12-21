package local.estudiovocal

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import kotlin.math.*

class Studio(app:Application){
    private val viewModelScope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var activeRoute:AudioRoute?=null
    private val routes=Routes(app){removed->if(activeRoute?.ids?.any{it in removed}==true){
        if(calibrating)cancelCalibration() else if(playing)stop()
        say(tr(R.string.ui_cambio_la_ruta_de_audio_comprueba_el_ajuste_de))
    }}
    var routeText by mutableStateOf("");private set
    private var calibratedRoute:AudioRoute?=null
    var calibrationInfo by mutableStateOf("");private set
    fun clearCalibration(){
        if(!idle)return
        val route=calibratedRoute?:return
        routes.clear(route);routeText=route.label+" · 0 ms"
        calibratedRoute=null;calibrationInfo="";say(tr(R.string.calibration_removed))
    }
    var calibrating by mutableStateOf(false);private set
    var tapsMode by mutableStateOf(false);private set
    var taps by mutableIntStateOf(0);private set
    var attenuation by mutableIntStateOf(0);private set
    private val tapErrors=mutableListOf<Int>()
    private var lastBeat=-1L
    private var calibrationFile:File?=null
    private var calibrationJob:Job?=null
    private var requestPending=false
    val library=(app as? VocalApp)?.library?:Library(app)
    private val prefs=app.getSharedPreferences("sesion",0)
    var guideLevel by mutableIntStateOf(prefs.getInt("guide_level",100).coerceIn(0,100));private set
    var reduceEcho by mutableStateOf(prefs.getBoolean("reduce_speaker_echo",true));private set
    var guideWarning by mutableStateOf("");private set
    var guideReport by mutableStateOf("");private set
    var takeLevel by mutableIntStateOf(0);private set
    private var expectedOutput=0
    private var protectTake=false
    private var takePlan:GuidePlan?=null
    private var routeCheck:Job?=null
    fun configureGuide(level:Int,protect:Boolean){
        if(!idle)return
        guideLevel=level.coerceIn(0,100);reduceEcho=protect
        prefs.edit().putInt("guide_level",guideLevel).putBoolean("reduce_speaker_echo",reduceEcho).apply()
    }
    fun dismissReport(){guideReport=""}
    var spoken by mutableStateOf(prefs.getBoolean("spoken_prompts",false));private set
    private val voicePrompts=VoicePrompts(app){say(tr(R.string.ui_sin_voz_local))}
    fun configureSpeech(enabled:Boolean){spoken=enabled;prefs.edit().putBoolean("spoken_prompts",enabled).apply();voicePrompts.enable(enabled)}
    var dir by mutableStateOf(File(library.root,prefs.getString("actual","ninguna")!!));private set
    var song by mutableStateOf(Song());private set
    var track by mutableIntStateOf(0)
    var selected by mutableStateOf<String?>(null)
    val clip get()=song.clips.find{it.id==selected}
    var cursor by mutableLongStateOf(0)
    var playing by mutableStateOf(false);private set
    var recording by mutableStateOf(false);private set
    var busy by mutableStateOf("");private set
    var message by mutableStateOf("");private set
    var noticeId by mutableIntStateOf(0);private set
    var testingLevel by mutableStateOf(false);private set
    var saturated by mutableStateOf(false);private set
    var leadRemaining by mutableLongStateOf(0);private set
    var countIn by mutableStateOf(prefs.getBoolean("count_in",true));private set
    var preRoll by mutableIntStateOf(prefs.getInt("pre_roll",0));private set
    fun setPreparation(count:Boolean,seconds:Int){
        countIn=count;preRoll=seconds.coerceIn(0,6)
        prefs.edit().putBoolean("count_in",countIn).putInt("pre_roll",preRoll).apply()
    }
    var level by mutableIntStateOf(0);private set
    var elapsed by mutableLongStateOf(0);private set
    private var ticker:Job?=null
    private var origin=0L
    private val history=mutableStateListOf<Song>()
    private val future=mutableStateListOf<Song>()
    val canUndo get()=history.isNotEmpty()
    val canRedo get()=future.isNotEmpty()
    val idle get()=!playing&&!testingLevel&&busy.isEmpty()&&guideWarning.isEmpty()
    init{
        if(dir !in library.sessionFolders())dir=projects().firstOrNull()?.first?:library.create(Song())
        activate(dir)
        viewModelScope.launch(Dispatchers.IO){library.purgeDeletedSessions()}
        if(spoken)voicePrompts.enable(true)
    }
    fun say(s:String){message=localizedAudioMessage(s);noticeId++}
    fun activate(folder:File){
        try{val (current,undo,redo)=library.savedState(folder);dir=folder;song=current
            history.clear();history.addAll(undo);future.clear();future.addAll(redo);selected=null;cursor=0;track=0;guideReport=""
            recover(0);prefs.edit().putString("actual",folder.name).apply()
        }catch(e:Exception){say(e.message?:tr(R.string.ui_no_se_pudo_abrir_la_sesion))}
    }
    fun newSong(name:String){if(idle)runCatching{activate(library.create(Song(name=name.trim().ifEmpty{tr(R.string.ui_sesion_vocal)})))}.onFailure{say(it.message?:tr(R.string.ui_error_al_crear))}}
    fun projects(includeUnreadable:Boolean=false)=library.sessionFolders().mapNotNull{folder->
        val name=runCatching{library.load(folder).name}.getOrNull()
        if(name!=null)folder to name
        else if(includeUnreadable)folder to tr(R.string.session_unreadable,folder.name.take(8))
        else null
    }
    fun deleteProject(folder:File){
        if(!idle)return
        val deletingActive=folder==dir
        job{
            try{
                val (replacement,removed)=work(tr(R.string.session_deleting)){
                    val next=if(deletingActive)
                        projects().firstOrNull{it.first!=folder}?.first?:library.create(Song())
                    else null
                    next to library.deleteSession(folder)
                }
                if(replacement!=null)activate(replacement)
                say(tr(if(removed)R.string.session_deleted else R.string.session_delete_incomplete))
            }catch(e:CancellationException){throw e}
            catch(e:Exception){say(tr(R.string.session_delete_error))}
        }
    }
    private fun commit(s:Song,undo:List<Song>,redo:List<Song>){
        val (past,next)=library.saveState(dir,s,undo,redo)
        history.clear();history.addAll(past);future.clear();future.addAll(next);song=s
        if(track !in s.lanes){track=0;selected=null}
    }
    fun change(s:Song){
        if(!idle||s==song)return
        try{commit(s,history+song,emptyList())}catch(e:Exception){say(e.message?:tr(R.string.ui_error_al_guardar))}
    }
    fun undo(redo:Boolean=false){
        if(!idle)return;val src=if(redo)future else history
        val s=src.lastOrNull()?:return
        try{if(redo)commit(s,history+song,future.dropLast(1)) else commit(s,history.dropLast(1),future+song);selected=null}catch(e:Exception){say(e.message?:tr(R.string.ui_error_al_guardar))}
    }
    fun select(t:Int,c:Clip?=null){if(idle){track=t;selected=c?.id}}
    fun toggleSolo(){
        val mix=song.mix
        change(song.copy(mix=mix.copy(solo=if(mix.solo==track)-1 else track)))
    }
    fun edit(c:Clip){change(song.copy(clips=song.clips.map{if(it.id==c.id)c else it}))}
    fun cut(kind:Int){
        val c=clip?:return;val pos=cursor-c.at
        if(kind<3&&pos !in 1 until c.length){say(tr(R.string.ui_coloca_el_cursor_dentro_de_la_toma));return}
        when(kind){
            0->edit(c.copy(at=cursor,offset=c.offset+pos,dryOffset=c.dryOffset+pos,length=c.length-pos))
            1->edit(c.copy(length=pos))
            2->{val a=c.copy(length=pos,fadeOut=0);val b=c.copy(id=uuid(),passes=null,at=cursor,offset=c.offset+pos,dryOffset=c.dryOffset+pos,length=c.length-pos,fadeIn=0)
                change(song.copy(clips=song.clips.filterNot{it.id==c.id}+a+b));selected=b.id}
            3->{change(song.copy(clips=song.clips.filterNot{it.id==c.id}));selected=null}
        }
    }
    fun duplicate(c:Clip){
        val at=c.at+c.length
        if(at>1_500_000_000L||at+c.length>2_000_000_000L||song.clips.size>=4096)return
        val next=c.copy(id=uuid(),passes=null,at=at)
        change(song.copy(clips=song.clips+next));select(next.track,next);cursor=at
    }
    fun move(c:Clip,at:Long,target:Int){
        if(!idle||target !in 0..4)return
        val placed=c.copy(track=target,at=at.coerceIn(0,min(1_500_000_000L,2_000_000_000L-c.length)))
        edit(placed);select(target,placed);cursor=placed.at
    }
    fun trim(c:Clip,edge:Long,left:Boolean){
        val sourceFrames=(File(dir,c.file).length()-44).coerceAtLeast(0)/2
        val changed=if(left){
            val raw=if(c.dryFile.isEmpty())c.offset else min(c.offset,c.dryOffset)
            val available=c.passes?.let{min(raw,((if(c.dryFile.isEmpty())c.offset else c.dryOffset)-it.offset(it.picked)).coerceAtLeast(0))}?:raw
            val delta=(edge-c.at).coerceIn(-min(c.at,available),c.length-1)
            c.copy(at=c.at+delta,offset=c.offset+delta,dryOffset=if(c.dryFile.isEmpty())0 else c.dryOffset+delta,length=c.length-delta)
        }else c.copy(length=(edge-c.at).coerceIn(1,minOf(min(sourceFrames-c.offset,c.passes?.let{it.offset(it.picked)+it.length(it.picked)-(if(c.dryFile.isEmpty())c.offset else c.dryOffset)}?:Long.MAX_VALUE).coerceAtLeast(1),1_500_000_000L,2_000_000_000L-c.at)))
        edit(changed.copy(fadeIn=min(changed.fadeIn,changed.length),fadeOut=min(changed.fadeOut,changed.length)))
    }
    fun placeChord(bar:Int,beat:Int,degree:Int,octave:Int,beats:Int){
        if(!idle || song.meter==0)return
        val n=Piano(bar,beat,degree,true,octave,beats)
        val start=n.bar*song.beats+n.beat
        val notes=song.notes.filterNot{it.bar==n.bar&&it.beat==n.beat}.map{old->
            val distance=start-old.bar*song.beats-old.beat
            if(distance in 1 until old.beats)old.copy(beats=distance) else old
        }
        change(song.copy(notes=notes+n.copy(beats=n.beats.coerceIn(1,noteLimit(n)))))
    }
    // Longest allowed length for a piano note: up to the next note and the 24-pulse file limit
    fun noteLimit(n:Piano):Int{
        val s=song;val at=n.bar*s.beats+n.beat
        val next=s.notes.map{it.bar*s.beats+it.beat}.filter{it>at}.minOrNull()
        return if(next==null)24 else min(24,next-at)
    }
    // Change the length of an existing piano note (in pulses)
    fun resizeNote(n:Piano,beats:Int){
        val b=beats.coerceIn(1,noteLimit(n))
        if(b!=n.beats&&idle)change(song.copy(notes=song.notes.map{if(it==n)it.copy(beats=b) else it}))
    }
    fun applySettings(settings:Song,count:Boolean){
        if(!idle)return
        val notes=if(settings.meter==0 || settings.meter==song.meter)song.notes else
            song.notes.map{it.copy(beat=it.beat.coerceAtMost(settings.beats-1))}
        change(settings.copy(notes=notes))
        setPreparation(count,preRoll)
    }
    private suspend fun <T> work(label:String,task:()->T):T{
        busy=label;return try{withContext(Dispatchers.IO){task()}}finally{busy=""}
    }
    private fun job(action:suspend ()->Unit){viewModelScope.launch{try{action()}catch(e:Exception){say(e.message?:tr(R.string.ui_no_se_pudo_completar_la_operacion))}}}
    internal suspend fun previewSpace():CleanupPreview{
        check(idle)
        val folder=dir
        return work(tr(R.string.space_checking)){library.previewCleanup(folder)}
    }
    internal suspend fun freeSpace(preview:CleanupPreview):CleanupResult {
        check(idle && dir==preview.folder)
        return work(tr(R.string.space_working)){library.releaseSpace(preview)}
    }
    fun improveVoice(){
        val s=song
        val t=track
        if(!idle || t !in 0..4 || s.clips.none{it.track==t})return
        val folder=dir
        job{
            val files=mutableListOf<File>()
            var saved=false
            try{
                val label=tr(R.string.auto_voice_label)
                val clips=work(tr(R.string.auto_voice_busy,trackName(t))){
                    s.clips.map{c->
                        if(c.track!=t)return@map c
                        val output=File(folder,uuid()+".wav")
                        files.add(output)
                        val gain=Native.autoVoice(File(folder,c.file).path,output.path,c.offset,c.length)
                        if(gain==0){
                            output.delete()
                            return@map c
                        }
                        check(checkWave(output)==c.length)
                        c.copy(file=output.name,offset=0,gain=gain,label=label,
                            dryFile=c.dryFile.ifEmpty{c.file},dryOffset=if(c.dryFile.isEmpty())c.offset else c.dryOffset,
                            dryGain=c.dryGain?:c.gain)
                    }
                }
                if(clips==s.clips){say(tr(R.string.ui_la_toma_esta_en_silencio));return@job}
                val volumes=if(s.linked(t))s.volumes else s.volumes.setting(t,1000)
                commit(s.copy(clips=clips,volumes=volumes),history+s,emptyList())
                saved=true
                say(tr(R.string.auto_voice_done,trackName(t)))
            }finally{if(!saved)files.forEach{it.delete()}}
        }
    }
    fun normalize(){
        val c=clip?:return;if(!idle)return
        job{val p=work(tr(R.string.ui_analizando_nivel)){peak(File(dir,c.file),c)}
            if(p>0)edit(c.copy(gain=(29204.0/p*1000).roundToInt().coerceIn(1,32000)))else say(tr(R.string.ui_la_toma_esta_en_silencio))}
    }
    fun process(mode:Int,steps:Int,strength:Float){
        val c=clip?:return;if(!idle)return
        val destTrack=if(steps==0)c.track else song.freeVoiceTracks(c).firstOrNull()
        if(destTrack==null){say(tr(R.string.ui_las_cinco_pistas_ya_tienen_voces_en_ese_tramo));return}
        val name=uuid()+".wav";val output=File(dir,name);val source=File(dir,c.file);val s=song
        job{try{work(tr(R.string.ui_procesando_la_voz)){Native.effect(source.path,output.path,c.offset,c.length,mode,s.root,s.minor,steps,strength,c.at,s.chordData())}
            val label=if(mode!=1)tr(R.string.ui_voz_limpia) else if(steps==0)tr(R.string.ui_voz_afinada) else tr(R.string.ui_armonia)
            val rendered=c.copy(id=if(steps==0)c.id else uuid(),passes=if(steps==0)c.passes else null,track=destTrack,file=name,offset=0,label=label,
                dryFile=c.dryFile.ifEmpty{c.file},dryOffset=if(c.dryFile.isEmpty())c.offset else c.dryOffset)
            if(steps==0)edit(rendered)else change(song.copy(clips=song.clips+rendered))
            select(destTrack,rendered);say(tr(R.string.ui_saved_clip,label))
        }catch(e:Exception){output.delete();throw e}}
    }
    fun fillHarmonies(){
        val c=clip?:return;if(!idle)return
        val s=song;val available=s.freeVoiceTracks(c)
        if(available.isEmpty()){say(tr(R.string.ui_las_cinco_pistas_ya_tienen_voces_en_ese_tramo));return}
        job{val prepared=mutableListOf<Clip>();val files=mutableListOf<File>()
            try{work(tr(R.string.ui_generando_armonias_por_turnos)){available.forEachIndexed{i,t->
                val out=File(dir,uuid()+".wav");files.add(out)
                Native.effect(File(dir,c.file).path,out.path,c.offset,c.length,1,s.root,s.minor,harmonySteps[i],1f,c.at,s.chordData())
                prepared.add(c.copy(id=uuid(),passes=null,file=out.name,track=t,offset=0,label=tr(R.string.ui_armonia_2)+(i+1),dryFile=c.dryFile.ifEmpty{c.file},dryOffset=if(c.dryFile.isEmpty())c.offset else c.dryOffset))
            }};change(s.copy(clips=s.clips+prepared));say(tr(R.string.ui_armonias_creadas)+prepared.size)}
            catch(e:Exception){files.forEach{it.delete()};throw e}}
    }
    private val journal get()=File(dir,"captura.json")
    private fun recover(correction:Long){
        if(!journal.isFile)return
        val j=JSONObject(journal.readText());val name=j.getString("file");val f=File(dir,name)
        if(f.isFile&&f.length()>44&&song.clips.none{it.file==name}){
            val frames=repairWave(f);val pos=j.getLong("at")+correction+(j.optInt("ruta",0)+song.latency)*48L
            val skip=(-pos).coerceIn(0,frames)
            val loop=LoopRegion.read(j.optJSONArray("loop"))
            val c=if(loop.enabled)loopTake(name,j.getInt("track"),loop,frames,pos-loop.a)
                else if(frames>skip)Clip(file=name,track=j.getInt("track"),at=max(0,pos),offset=skip,length=frames-skip) else null
            if(c!=null){commit(song.copy(clips=song.clips+c),history+song,emptyList());selected=c.id;viewModelScope.launch(Dispatchers.IO){runCatching{WavePeaks.index(f,1)}}}
        }
        if(f.isFile&&f.length()<=44)f.delete()
        journal.delete()
    }
    fun start(record:Boolean,solo:Int=-1){
        if(!idle)return
        if(!record){begin(false,if(solo>=0)solo else song.mix.solo);return}
        if(track !in 0..4){say(tr(R.string.ui_selecciona_una_pista_de_voz));return}
        guideReport="";expectedOutput=0;protectTake=false;takeLevel=0
        if(guideLevel==0||!song.hasGuide(countIn)){requestCapture();return}
        // Inspect the stream Android actually selected, not the list of connected devices.
        // The probe is silent and never opens the microphone or creates a take.
        busy=tr(R.string.guide_checking_output)
        routeCheck=viewModelScope.launch{
            val output=try{
                library.prepare(dir,Song(meter=0,click=false),false)
                Native.start(0,"")
                try{
                    var found=routes.output()
                    for(attempt in 1..8){if(found!=null)break;delay(35);found=routes.output()}
                    found
                }finally{Native.stop()}
            }catch(e:CancellationException){throw e}catch(_:Exception){null}
            finally{busy=""}
            if(output==null||isSpeaker(output.type)){
                guideWarning=tr(if(output==null)R.string.guide_unknown else R.string.guide_speaker)
            }else{
                expectedOutput=output.id;takeLevel=guideLevel;requestCapture()
            }
        }
    }
    fun cancelRouteCheck(){routeCheck?.cancel();routeCheck=null;guideWarning=""}
    fun acceptGuide(mute:Boolean){
        if(guideWarning.isEmpty())return
        guideWarning="";protectTake=reduceEcho&&!mute
        takeLevel=guideVolume(guideLevel,protectTake,mute)
        requestCapture()
    }
    private fun requestCapture(){
        requestPending=true;busy=tr(R.string.ui_abriendo_microfono)
        try{CaptureService.attach(library.context)}catch(e:Exception){requestPending=false;busy="";say(e.message?:tr(R.string.ui_microfono_no_disponible))}
    }
    fun startFromService(){if(!requestPending)return;requestPending=false;busy="";begin(true,-1)}
    private fun begin(record:Boolean,solo:Int){
        if(!idle)return
        if(record&&track !in 0..4){say(tr(R.string.ui_selecciona_una_pista_de_voz));return}
        val region=song.loop.takeIf{it.enabled&&it.valid}
        if(region!=null)cursor=region.a
        if(region==null&&!record&&song.end<=cursor&&!(song.meter!=0&&song.click)){if(song.end==0L){say(tr(R.string.ui_anade_una_toma_o_una_nota_de_piano));return};cursor=0}
        val path=if(record)File(dir,uuid()+".wav").path else ""
        try{
            val monitor=if(record)song.mix.solo else solo
            library.prepare(dir,song,song.click&&(monitor<0||monitor==6),monitor)
            origin=cursor
            if(record)library.atomic(journal,JSONObject().put("file",File(path).name).put("track",track).put("at",origin).put("loop",region?.json()).toString())
            val count=song.countFrames(record && countIn)
            val lead=if(record)max(count,min(cursor,preRoll*RATE.toLong())) else 0L
            Native.startTake(origin,path,lead,count,region?.a?:0,region?.b?:0,if(record)takeLevel else 100,if(record)expectedOutput else 0)
            playing=true;recording=record;leadRemaining=lead;elapsed=-lead;message="";saturated=false
            activeRoute=routes.active()
            if(record){
                val requested=takeLevel
                takeLevel=Native.status(8).toInt()
                if(takeLevel!=requested)guideReport=tr(R.string.guide_route_changed)
                takePlan=if(takeLevel>0)GuidePlan(origin,lead,count,region,takeLevel,protectTake) else null
                val j=JSONObject(journal.readText()).put("ruta",routes.offset(activeRoute));library.atomic(journal,j.toString())
                calibratedRoute=null;calibrationInfo="";routeText=tr(R.string.guide_unknown_short)
                activeRoute?.let{routeText=it.label+" · "+routes.offset(it)+tr(R.string.ui_ms);if(it.bluetooth)say(tr(R.string.ui_bluetooth_activo_los_audifonos_con_cable_reducen_el_retardo))}}
            if(record&&lead==0L)signalCapture(true)
            attenuation=0
            ticker=viewModelScope.launch{while(playing){val raw=Native.status(0)-lead
                elapsed=if(region!=null&&raw>=0)raw%(region.b-region.a) else raw;val previousLead=leadRemaining;leadRemaining=max(0L,-elapsed);if(record&&previousLead>0&&leadRemaining==0L)signalCapture(true);readLevel();attenuation=max(attenuation,Native.status(3).toInt())
                if(Native.status(2)!=0L){stop();say(tr(R.string.ui_audio_interrumpido_se_conservo_la_parte_capturada));break}
                if(region==null&&!record&&song.end>origin&&origin+elapsed>=song.end){stop();break}
                delay(45)}}
        }catch(e:Exception){runCatching{Native.stop();recover(0)};playing=false;recording=false;CaptureService.detach(library.context);say(e.message?:tr(R.string.ui_no_se_pudo_iniciar_la_grabacion))}
    }
    fun stop(){
        if(!playing)return;ticker?.cancel();ticker=null
        val wasRecording=recording;val guideGaps=Native.status(7)
        var analysis:Pair<Clip,Long>?=null
        try{val delta=Native.stop();if(wasRecording){
            val before=song.clips.size;recover(delta)
            if(song.clips.size>before){
                signalCapture(false)
                if(guideGaps>0){guideReport=tr(R.string.ui_toma_guardada_la_guia_tuvo_un_salto_durante_la);say(guideReport)}
                else analysis=song.clips.last() to delta
            }
            else say(tr(R.string.ui_cuenta_previa_cancelada))
        };cursor=origin}
        catch(e:Exception){say(e.message?:tr(R.string.ui_no_se_pudo_finalizar_la_toma));runCatching{recover(0)}}
        finally{playing=false;recording=false;activeRoute=null;level=0;elapsed=0;leadRemaining=0;if(wasRecording)CaptureService.detach(library.context)}
        val plan=takePlan;takePlan=null
        if(plan!=null)analysis?.let{(c,delta)->inspectTake(c,plan,delta)}
    }
    private fun inspectTake(c:Clip,plan:GuidePlan,delta:Long){
        val folder=dir
        val source=File(folder,c.file)
        val output=if(plan.protect)File(folder,uuid()+".wav") else null
        job{
            var keep=false
            try{
                val result=work(tr(R.string.guide_checking)){
                    plan.inspect(source,output,delta)
                }
                if(result==2&&output!=null){
                    val processed=c.copy(file=output.name,dryFile=c.file,dryOffset=c.offset,label=tr(R.string.guide_clean_label))
                    commit(song.copy(clips=song.clips.map{if(it.id==c.id)processed else it}),history+song,emptyList())
                    keep=true
                    viewModelScope.launch(Dispatchers.IO){runCatching{WavePeaks.index(output,1)}}
                }
                if(result>0)guideReport=tr(if(keep)R.string.guide_cleaned else R.string.guide_detected)
            }catch(e:Exception){guideReport=tr(R.string.guide_failed)}
            finally{if(!keep)output?.delete()}
        }
    }
    private fun signalCapture(start:Boolean){
        say(if(start&&activeRoute?.bluetooth==true)tr(R.string.ui_grabando)+" · "+tr(R.string.ui_bluetooth_activo_los_audifonos_con_cable_reducen_el_retardo) else if(start)tr(R.string.ui_grabando) else tr(R.string.ui_toma_guardada))
        if(spoken&&(!start||activeRoute?.speaker==false))voicePrompts.speak(if(start)tr(R.string.ui_grabando) else tr(R.string.ui_toma_guardada))
        val vibrator=library.context.getSystemService(android.os.Vibrator::class.java)
        if(vibrator?.hasVibrator()==true)vibrator.vibrate(android.os.VibrationEffect.createOneShot(30,android.os.VibrationEffect.DEFAULT_AMPLITUDE))
    }
    private fun readLevel(){level=Native.status(1).toInt();if(level>=32767)saturated=true}
    fun testLevel(){
        if(!idle)return
        try{
            library.prepare(dir,Song(meter=0,click=false),false);Native.start(0,"/dev/null")
            testingLevel=true;saturated=false;level=0
            ticker=viewModelScope.launch{while(testingLevel){readLevel()
                if(Native.status(2)!=0L){stopLevel();say(tr(R.string.ui_se_interrumpio_la_prueba_de_nivel));break}
                delay(70)}}
        }catch(e:Exception){runCatching{Native.stop()};say(e.message?:tr(R.string.ui_microfono_no_disponible))}
    }
    fun stopLevel(){if(testingLevel){ticker?.cancel();runCatching{Native.stop()};testingLevel=false;level=0}}
    fun export(uri:Uri,format:String,stem:Int=-1,options:ExportOptions=ExportOptions()){
        if(!idle)return;val snapshot=song;val folder=dir
        job{work(tr(R.string.ui_exportando)){val resolver=library.context.contentResolver
            if(format=="proyecto"){resolver.openOutputStream(uri,"wt")!!.use{library.backup(folder,snapshot,it)}}
            else{
                val rendered=File.createTempFile("mezcla-",".tmp",library.context.cacheDir)
                try{library.prepare(folder,snapshot,false,stem,export=true)
                    val end=snapshot.duration(stem,true)
                    var trim=1.0;var pass=0
                    while(true){
                        Native.exportMix(rendered.path,end,format=="mp3",options.channels,options.bitrate,options.streaming,trim)
                        if(format!="mp3"||!options.streaming)break
                        val decoded=File.createTempFile("pico-",".wav",library.context.cacheDir)
                        val peak=try{AudioImport.decode(library.context,Uri.fromFile(rendered),decoded);Native.filePeak(decoded.path)}finally{decoded.delete()}
                        if(peak<=.89125)break
                        require(++pass<=3){tr(R.string.ui_no_se_pudo_verificar_el_pico_real_del_mp3)};trim*=.875/peak
                    }
                    resolver.openOutputStream(uri,"wt")!!.use{dest->rendered.inputStream().use{it.copyTo(dest)}}}
                finally{rendered.delete()}
            }};say(tr(R.string.ui_exportacion_guardada))}
    }
    fun importProject(uri:Uri){
        if(!idle)return
        job{val folder=work(tr(R.string.ui_abriendo_proyecto)){library.context.contentResolver.openInputStream(uri)!!.use{library.restore(it)}};activate(folder);say(tr(R.string.ui_proyecto_abierto))}
    }
    private var comparison:Job?=null
    fun cancelComparison(){comparison?.cancel();comparison=null}
    fun compareVoice(noise:Boolean=false,strength:Float=.45f){
        val c=clip?:return;if(!idle)return
        val folder=dir;val length=min(c.length,4L*RATE);val s=song
        val dryMix=s.mix.copy(preset=s.mix.preset.setting(c.track,0),send=s.mix.send.setting(c.track,0))
        comparison=viewModelScope.launch{
            val files=mutableListOf<File>();busy=tr(R.string.ui_preparando_comparacion)
            try{
                val versions=withContext(Dispatchers.IO){
                    if(!noise)listOf(s.copy(clips=listOf(c),mix=dryMix),s.copy(clips=listOf(c)))
                    else listOf(0,2).map{mode->
                        val f=File.createTempFile("escucha-",".wav",folder);files.add(f)
                        Native.effect(File(folder,c.file).path,f.path,c.offset,length,mode,s.root,s.minor,0,strength,c.at,longArrayOf())
                        s.copy(clips=listOf(c.copy(file=f.name,offset=0,length=length)),mix=dryMix)
                    }
                }
                val levels=withContext(Dispatchers.IO){versions.map{library.prepare(folder,it,false,c.track);Native.segmentLufs(c.at,length)}}
                val reference=levels.filter{it.isFinite()}.minOrNull()?:error(tr(R.string.ui_la_toma_esta_en_silencio))
                versions.forEachIndexed{i,v->
                    val gain=if(levels[i].isFinite())10.0.pow((reference-levels[i])/20)else 1.0
                    library.prepare(folder,v.copy(mix=v.mix.copy(master=(v.mix.master*gain).roundToInt())),false,c.track)
                    busy=if(noise)listOf(tr(R.string.ui_a_limpieza_clasica),tr(R.string.ui_b_rnnoise_0_2))[i]else listOf(tr(R.string.ui_a_voz_original),tr(R.string.ui_b_cadena_vocal))[i]
                    Native.start(c.at,"")
                    try{while(Native.status(0)<length){check(Native.status(2)==0L){tr(R.string.ui_se_interrumpio_la_escucha)};delay(20)}}finally{Native.stop()}
                    delay(250)
                }
                say(tr(R.string.ui_comparacion_terminada))
            }catch(e:CancellationException){throw e}catch(e:Exception){say(e.message?:tr(R.string.ui_fallo_la_comparacion))}
            finally{files.forEach{it.delete()};busy="";comparison=null}
        }
    }
    fun importBase(uri:Uri){
        if(!idle)return
        val folder=dir;val f=File(folder,uuid()+".wav")
        job{try{val base=work(tr(R.string.ui_preparando_la_base)){val frames=AudioImport.decode(library.context,uri,f)
                val name=library.context.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0)else null}
                WavePeaks.index(f,2);BaseTrack(f.name,frames,name?.take(100)?:tr(R.string.ui_instrumental))}
            change(song.copy(base=base));select(7);cursor=0;say(tr(R.string.ui_base_importada))}
            catch(e:Exception){f.delete();throw e}}
    }
    fun beginCalibration(byTap:Boolean){
        if(!idle)return
        tapsMode=byTap;taps=0;lastBeat=-1;tapErrors.clear();message="";calibrationInfo="";calibratedRoute=null
        val file=File.createTempFile("calibracion-",".wav",library.context.cacheDir);calibrationFile=file
        try{library.prepare(dir,Song(meter=0,click=false),false,calibration=if(byTap)2 else 1)
            Native.start(0,if(byTap)"/dev/null" else file.path)
            activeRoute=routes.active()?:error(tr(R.string.ui_android_no_identifico_la_entrada_y_salida_usa_el))
            routeText=activeRoute!!.label;busy=tr(R.string.ui_calibrando);calibrating=true
            calibrationJob=viewModelScope.launch{
                val time=android.os.SystemClock.elapsedRealtime()
                while(calibrating){
                    if(Native.status(2)!=0L){cancelCalibration();say(tr(R.string.ui_el_audio_se_interrumpio_repite_la_prueba));break}
                    if(!byTap&&Native.status(0)>RATE*4.5){finishCalibration();break}
                    if(android.os.SystemClock.elapsedRealtime()-time>18000){cancelCalibration();say(tr(R.string.ui_prueba_terminada_repite_y_toca_siguiendo_el_pulso));break}
                    delay(30)
                }
            }
        }catch(e:Exception){runCatching{Native.stop()};file.delete();activeRoute=null;calibrationFile=null;say(e.message?:tr(R.string.ui_error_de_calibracion))}
    }
    fun tapBeat(){
        if(!calibrating||!tapsMode)return
        val frame=Native.status(6);val beat=(frame/24000.0).roundToLong()
        if(beat<2||beat==lastBeat)return
        lastBeat=beat;tapErrors.add(((frame-beat*24000)/48).toInt());taps=tapErrors.size
        if(taps>=8)finishCalibration()
    }
    private fun finishCalibration(){
        val r=activeRoute?:return;val file=calibrationFile?:return
        val byTap=tapsMode;val errors=tapErrors.sorted()
        val delta=try{Native.stop()}catch(e:Exception){cancelCalibration();say(tr(R.string.ui_se_interrumpio_la_medicion));return}
        calibrating=false;activeRoute=null;calibrationFile=null;busy=""
        job{try{val result=work(tr(R.string.ui_midiendo_desfase)){if(byTap)stableCalibration(errors.map{it.toDouble()},true) else AcousticTest.inspect(file,delta)}
            val ms=result.adjustment
            routes.save(r,ms);calibratedRoute=r;routeText=r.label+" · "+ms+tr(R.string.ui_ms)
            calibrationInfo=tr(R.string.calibration_quality,result.accepted,if(byTap)8 else 5,result.spread)
            say(tr(R.string.ui_ajuste_guardado_para)+routeText)}
            finally{file.delete()}}
    }
    fun cancelCalibration(){if(!calibrating)return
        calibrationJob?.cancel();runCatching{Native.stop()};calibrating=false;activeRoute=null;busy="";calibrationFile?.delete();calibrationFile=null}

}
