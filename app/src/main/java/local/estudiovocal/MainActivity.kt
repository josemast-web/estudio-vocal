package local.estudiovocal

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.*

internal fun trackName(t:Int)=when(t){5->tr(R.string.ui_piano);6->tr(R.string.ui_click);7->tr(R.string.ui_base);else->tr(R.string.ui_voz)+(t+1)}
internal fun meterName(m:Int)=when(m){0->tr(R.string.ui_libre);6->tr(R.string.ui_6_8);else->"$m/4"}

class MainActivity:ComponentActivity(){
    private val studio get()=(application as VocalApp).studio
    private val backups get()=(application as VocalApp).backups
    private var exportOptions=ExportOptions()
    private var exportKind="mp3"
    private var exportTrack=-1
    private var checkingLevel=false
    private val mic=registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){grants->
        val ok=grants[Manifest.permission.RECORD_AUDIO]==true
        if(ok&&lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)){if(checkingLevel)studio.testLevel() else studio.start(true)} else if(!ok)studio.say(tr(R.string.ui_activa_el_permiso_de_microfono_para_grabar_una_voz))
    }
    private val picker=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){r->
        if(r.resultCode==RESULT_OK)r.data?.data?.let{studio.export(it,exportKind,exportTrack,exportOptions)}
    }
    private val backing=registerForActivityResult(ActivityResultContracts.OpenDocument()){it?.let(studio::importBase)}
    private val opener=registerForActivityResult(ActivityResultContracts.OpenDocument()){it?.let(studio::importProject)}
    private val backupFolder=registerForActivityResult(ActivityResultContracts.OpenDocumentTree()){uri->
        if(uri!=null)lifecycleScope.launch{
            try{withContext(Dispatchers.IO){backups.folder(uri)}}
            catch(e:CancellationException){throw e}
            catch(e:Exception){studio.say(tr(R.string.backup_folder_error))}
        }
    }
    override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState)
        backups.ensureSchedule()
        exportKind=savedInstanceState?.getString("format")?:"mp3";exportTrack=savedInstanceState?.getInt("stem",-1)?:-1
        exportOptions=ExportOptions(savedInstanceState?.getInt("ch",2)?:2,savedInstanceState?.getInt("rate",256)?:256,savedInstanceState?.getBoolean("stream")?:false)
        checkingLevel=savedInstanceState?.getBoolean("level_test")?:false
        val helpStart=if(savedInstanceState==null)HelpProgress.pending(this).also{if(it>=0)HelpProgress.done(this,it)} else -1
        Appearance.load(this)
        setContent{
            val p=Appearance.palette
            val scheme=if(p.dark)darkColorScheme(primary=Aqua,secondary=Gold,background=Paper,surface=Panel,onSurface=Ink,onPrimary=Paper)
                else lightColorScheme(primary=Aqua,onPrimary=Paper,secondary=Gold,onSecondary=Paper,background=Paper,onBackground=Ink,surface=Panel,onSurface=Ink,
                    onSurfaceVariant=Muted,outline=Grid,outlineVariant=Grid,secondaryContainer=Aqua.copy(alpha=.18f),onSecondaryContainer=Ink,
                    surfaceContainerLowest=Paper,surfaceContainerLow=Panel,surfaceContainer=Panel,surfaceContainerHigh=Panel,surfaceContainerHighest=Panel,
                    inverseSurface=Ink,inverseOnSurface=Paper)
            SideEffect{
                window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(p.paper.toArgb()))
                androidx.core.view.WindowCompat.getInsetsController(window,window.decorView).run{
                    isAppearanceLightStatusBars=!p.dark;isAppearanceLightNavigationBars=!p.dark}
            }
            MaterialTheme(colorScheme=scheme){
            SessionScreen(studio,helpStart,onRecord={test->checkingLevel=test;if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){if(test)studio.testLevel() else studio.start(true)}else mic.launch(
                if(android.os.Build.VERSION.SDK_INT>=33)arrayOf(Manifest.permission.RECORD_AUDIO,Manifest.permission.POST_NOTIFICATIONS)else arrayOf(Manifest.permission.RECORD_AUDIO))},
                save={format,stem,options->exportKind=format;exportTrack=stem;exportOptions=options
                    val mime=when(format){"mp3"->"audio/mpeg";"wav"->"audio/wav";else->"application/zip"}
                    val ext=if(format=="proyecto")"vocal.zip" else format
                    val title=studio.song.name.replace(Regex("[^\\p{L}\\p{N} _-]"),"_")+(if(stem>=0)" - "+trackName(stem) else "")+"."+ext
                    picker.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).setType(mime).addCategory(Intent.CATEGORY_OPENABLE)
                        .putExtra(Intent.EXTRA_LOCAL_ONLY,true).putExtra(Intent.EXTRA_TITLE,title))},
                importBase={backing.launch(arrayOf("audio/*","application/octet-stream"))},open={opener.launch(arrayOf("application/zip","application/octet-stream","application/x-zip-compressed"))},
                backups=backups,chooseBackupFolder={backupFolder.launch(backups.status.value.folder)})
            DisposableEffect(studio.playing){if(studio.playing)window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                onDispose{window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)}}
        }}
    }
    override fun onSaveInstanceState(outState:Bundle){outState.putBoolean("level_test",checkingLevel);outState.putString("format",exportKind);outState.putInt("stem",exportTrack);outState.putInt("ch",exportOptions.channels);outState.putInt("rate",exportOptions.bitrate);outState.putBoolean("stream",exportOptions.streaming);super.onSaveInstanceState(outState)}
    override fun onStop(){studio.cancelRouteCheck();studio.stopLevel();studio.cancelCalibration();studio.cancelComparison();if(!studio.recording)studio.stop();super.onStop()}
}
@Composable internal fun Choice(title:String,value:String,opts:List<String>,select:(Int)->Unit){
    var opened by remember{mutableStateOf(false)}
    Box{OutlinedButton(onClick={opened=true},contentPadding=PaddingValues(horizontal=10.dp,vertical=3.dp)){Text(if(title.isEmpty())value else tr(R.string.ui_choice_value,title,value))}
        DropdownMenu(opened,{opened=false}){opts.forEachIndexed{i,label->DropdownMenuItem(text={Text(label)},onClick={opened=false;select(i)})}}}
}
@Composable internal fun Action(label:String,onClick:()->Unit,enabled:Boolean=true){
    TextButton(onClick=onClick,enabled=enabled,contentPadding=PaddingValues(horizontal=8.dp,vertical=0.dp)){Text(label)}
}
@Composable internal fun DialogPanel(title:String,close:()->Unit,content:@Composable ColumnScope.()->Unit){
    AlertDialog(onDismissRequest=close,title={Text(title)},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp),content=content)},
        confirmButton={TextButton(onClick=close){Text(tr(R.string.ui_cerrar))}})
}
private enum class PanelId(val title:Int){
    prepare(R.string.ui_preparar_grabacion),
    mixer(R.string.ui_mezclador),
    calibration(R.string.ui_calibrar_audio),
    edit(R.string.ui_editar_toma),
    settings(R.string.ui_ajustes_musicales),
    effects(R.string.ui_efectos_vocales),
    exportAudio(R.string.ui_exportar),
    sessions(R.string.ui_abrir_sesion),
    newSong(R.string.ui_nueva_sesion),
    rename(R.string.ui_cambiar_nombre),
    help(R.string.ui_ayuda),
    licenses(R.string.ui_licencias),
    cleanup(R.string.space_title),
    deleteSession(R.string.session_delete_title),
    backups(R.string.backup_title),
    volume(R.string.track_volume),
    loop(R.string.loop_title),
    passes(R.string.passes_title),
    importProject(R.string.ui_importar_proyecto), none(0), guide(0), topic(0)
}
@Composable private fun SessionScreen(vm:Studio,helpStart:Int,onRecord:(Boolean)->Unit,save:(String,Int,ExportOptions)->Unit,
    importBase:()->Unit,open:()->Unit,backups:AutomaticBackups,chooseBackupFolder:()->Unit){
    val s=vm.song
    var dialog by rememberSaveable(stateSaver=androidx.compose.runtime.saveable.Saver<PanelId,String>(
        save={it.name},restore={saved->PanelId.entries.firstOrNull{it.name==saved}?:PanelId.none}
    )){mutableStateOf(if(helpStart>=0)PanelId.guide else PanelId.none)}
    var topicIndex by rememberSaveable{mutableIntStateOf(helpStart.coerceAtLeast(0))}
    var fades by rememberSaveable{mutableStateOf(false)}
    var menu by remember{mutableStateOf(false)}
    var snapMenu by remember{mutableStateOf(false)}
    val view=rememberSaveable(vm.dir,saver=listSaver(save={listOf(it.start,it.bars)},restore={Viewport(it[0] as Long,it[1] as Double)})){Viewport(0,4.0)}
    val span=view.span(s);val start=view.start
    val current=(vm.cursor+vm.elapsed).coerceAtLeast(0)
    LaunchedEffect(vm.playing,current/span){if(vm.playing&&(current<view.start||current>=view.start+span))view.seek(current/span*span)}
    var grid by rememberSaveable{mutableIntStateOf(1)}
    val bounds=remember{mutableStateMapOf<Int,Rect>()}
    var preview by remember{mutableStateOf<ClipPreview?>(null)}
    LaunchedEffect(vm.dir,s,vm.playing){preview=null}
    val snacks=remember{SnackbarHostState()}
    val scope=rememberCoroutineScope()
    LaunchedEffect(vm.noticeId){if(vm.noticeId>0&&vm.message.isNotBlank())snacks.showSnackbar(vm.message)}
    val density=LocalDensity.current
    val labelWidth=with(density){(45.sp.toDp()+15.dp).coerceIn(60.dp,96.dp)}
    val laneHeight=with(density){(32.sp.toDp()+16.dp).coerceAtLeast(48.dp)}
    
    var pianoBounds by remember{mutableStateOf(Rect.Zero)}
    var chord by rememberSaveable{mutableStateOf(false)}
    var octave by rememberSaveable{mutableIntStateOf(4)}
    var duration by rememberSaveable{mutableIntStateOf(1)}
    fun addNote(degree:Int,pos:Long){
        if(!vm.idle||s.meter==0)return
        val tick=(pos/s.beatFrames).roundToInt().coerceIn(0,999*s.beats+s.beats-1)
        vm.place(Piano(tick/s.beats,tick%s.beats,degree,chord,octave,duration.coerceAtMost(s.beats)))
    }
    Box(Modifier.fillMaxSize().background(Paper).safeDrawingPadding()){
    Column(Modifier.fillMaxSize()){
        Row(Modifier.fillMaxWidth().padding(start=12.dp,end=4.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f).padding(vertical=2.dp)){
                Text(s.name,fontWeight=FontWeight.SemiBold,fontSize=15.sp,color=Ink,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(timeLabel(current),color=if(vm.recording)Coral else Ink,fontSize=22.sp,fontWeight=FontWeight.Medium,maxLines=1)
            }
            val musical=meterName(s.meter)+" · "+s.bpm+tr(R.string.ui_bpm)
            val keyName=noteNames[s.root]+if(s.minor)tr(R.string.ui_m) else tr(R.string.ui_m_2)
            Column(Modifier.clickable(enabled=vm.idle,onClickLabel=tr(R.string.ui_ajustes_musicales)){dialog=PanelId.settings}
                .heightIn(min=48.dp).padding(horizontal=5.dp),verticalArrangement=Arrangement.Center){
                Text(musical,color=Aqua,fontSize=13.sp);Text(keyName,color=Muted,fontSize=13.sp)
            }
            IconAction(StudioIcons.Undo,tr(R.string.ui_deshacer),{vm.undo()},vm.idle&&vm.canUndo)
            IconAction(StudioIcons.Redo,tr(R.string.ui_rehacer),{vm.undo(true)},vm.idle&&vm.canRedo)
            IconAction(StudioIcons.Export,tr(R.string.ui_exportar),{dialog=PanelId.exportAudio},vm.idle)
            Box{IconAction(StudioIcons.More,tr(R.string.ui_sesiones),{menu=true})
                DropdownMenu(menu,{menu=false}){
                    listOf(PanelId.sessions,PanelId.newSong,PanelId.rename,PanelId.importProject,PanelId.deleteSession,PanelId.backups,PanelId.cleanup).forEach{id->
                        DropdownMenuItem(text={Text(tr(id.title))},onClick={menu=false;if(id==PanelId.importProject)open()else dialog=id},enabled=vm.idle)}
                    HorizontalDivider()
                    DropdownMenuItem(text={Text(tr(R.string.ui_calibrar_audio))},onClick={menu=false;dialog=PanelId.calibration},enabled=vm.idle)
                    DropdownMenuItem(text={Text(tr(R.string.loop_edit))},onClick={menu=false;dialog=PanelId.loop},enabled=vm.idle)
                    HorizontalDivider()
                    // Three visible choices instead of a cycling item: the current one is marked and announced as selected.
                    Text(tr(R.string.theme_title),color=Muted,fontSize=13.sp,modifier=Modifier.padding(horizontal=12.dp,vertical=4.dp).semantics{heading()})
                    val ctx=androidx.compose.ui.platform.LocalContext.current
                    for((mode,name) in listOf(Appearance.SYSTEM to R.string.theme_system,Appearance.LIGHT to R.string.theme_light,Appearance.DARK to R.string.theme_dark)){
                        val chosen=Appearance.mode==mode
                        DropdownMenuItem(text={Text(tr(name))},onClick={Appearance.set(ctx,mode)},
                            leadingIcon={RadioButton(chosen,null)},modifier=Modifier.semantics{selected=chosen})
                    }
                    HorizontalDivider()
                    DropdownMenuItem(text={Text(tr(R.string.ui_ayuda))},onClick={menu=false;dialog=PanelId.help})
                    DropdownMenuItem(text={Text(tr(R.string.ui_licencias))},onClick={menu=false;dialog=PanelId.licenses})}}
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())){
            Row(Modifier.fillMaxWidth().background(Panel).horizontalScroll(rememberScrollState()),
                verticalAlignment=Alignment.CenterVertically){
                IconAction(StudioIcons.Previous,tr(R.string.ui_pagina_anterior),{view.seek(start-span)},start>0)
                IconAction(StudioIcons.Next,tr(R.string.ui_pagina_siguiente),{view.seek(start+span)})
                IconAction(StudioIcons.ZoomIn,tr(R.string.ui_zoom_2),{view.transform(0.0,2.0,.5,s)},view.bars>.25)
                IconAction(StudioIcons.ZoomOut,tr(R.string.ui_zoom),{view.transform(0.0,.5,.5,s)},view.bars<16)
                if(s.meter!=0){
                    val modes=listOf(tr(R.string.ui_libre),tr(R.string.ui_pulso),tr(R.string.ui_compas_2))
                    Box{
                        TextButton({snapMenu=true},contentPadding=PaddingValues(horizontal=5.dp)){
                            Text(tr(R.string.snap_mode,modes[grid]),maxLines=1,softWrap=false)
                        }
                        DropdownMenu(snapMenu,{snapMenu=false}){
                            modes.forEachIndexed{i,title->DropdownMenuItem(text={Text(title)},onClick={grid=i;snapMenu=false})}
                        }
                    }
                }
                if(vm.clip!=null)for(mode in listOf(false,true)){
                    val label=tr(if(mode)R.string.handles_fades else R.string.handles_edges)
                    FilterChip(selected=fades==mode,onClick={fades=mode},label={Text(label)},
                        modifier=Modifier.padding(horizontal=2.dp).semantics{contentDescription=tr(R.string.handles_title)+" · "+label})
                }
            }
            TimeRuler(s,view,labelWidth){if(vm.idle)vm.cursor=it}
            Column(Modifier.pinchTimeline(view,s,with(density){labelWidth.toPx()},vm.idle)){
            for(t in listOf(0,1,2,3,4,5,7,6)){
                val selected=vm.track==t
                val mute=when(t){6->!s.click||s.meter==0;7->s.mix.baseMute;else->s.muted[t]}
                val solo=s.mix.solo==t
                Row(Modifier.fillMaxWidth().background(if(selected)Panel else Paper),verticalAlignment=Alignment.CenterVertically){
                    val stripe=when(t){in 0..4->Aqua;5->Gold;7->Muted;else->Grid}
                    Column(Modifier.width(labelWidth).heightIn(min=laneHeight).selectable(selected,enabled=vm.idle,role=Role.Tab){vm.select(t)}
                        .drawBehind{drawRect(stripe,size=Size(3.dp.toPx(),size.height))}.padding(start=8.dp,end=5.dp,top=5.dp,bottom=5.dp),verticalArrangement=Arrangement.Center){
                        Text(trackName(t),color=if(selected)Aqua else Ink,fontSize=14.sp,fontWeight=if(selected)FontWeight.Bold else FontWeight.Normal)
                        if(mute||solo)Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                            if(mute)Icon(StudioIcons.Muted,tr(R.string.ui_silencio),Modifier.size(14.dp),tint=Muted)
                            if(solo)Icon(StudioIcons.Solo,tr(R.string.ui_solo),Modifier.size(14.dp),tint=Gold)
                        }
                    }
                    val modifier=Modifier.weight(1f).height(laneHeight).onGloballyPositioned{
                        val box=it.boundsInRoot();bounds[t]=box;if(t==5)pianoBounds=box
                    }
                    TimelineLane(vm,t,view,grid,current,modifier,bounds,fades,preview,{preview=it}){dialog=PanelId.edit}
                };HorizontalDivider(color=Grid,thickness=.5.dp)
            }}
            Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=6.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                if(s.clips.isEmpty()&&s.notes.isEmpty()&&s.base==null&&vm.idle&&vm.track<5)
                    Text(tr(R.string.empty_session_hint),color=Ink,fontSize=14.sp,modifier=Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(8.dp)).padding(12.dp))
                if(vm.track==5&&vm.idle){
                    if(s.meter==0)Action(tr(R.string.ui_elegir_compas_para_el_piano),{dialog=PanelId.settings}) else{
                        Row(horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically){
                            Choice("",if(chord)tr(R.string.ui_acordes) else tr(R.string.ui_notas),listOf(tr(R.string.ui_notas),tr(R.string.ui_acordes))){chord=it==1}
                            Choice(tr(R.string.ui_oct),octave.toString(),(2..6).map{it.toString()}){octave=it+2}
                            Choice("",duration.coerceAtMost(s.beats).toString()+tr(R.string.ui_pulsos),(1..s.beats).map{tr(R.string.ui_beat_count,it)}){duration=it+1}
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(2.dp)){
                            for(d in 0..6){
                                var keyBounds by remember{mutableStateOf(Rect.Zero)}
                                val name=noteNames[(s.root+s.scale[d])%12]
                                val third=s.midi(d+2,octave)-s.midi(d,octave);val fifth=s.midi(d+4,octave)-s.midi(d,octave)
                                val label=name+if(!chord)"" else if(fifth==6)"°" else if(third==3)"m" else ""
                                Box(Modifier.weight(1f).heightIn(min=48.dp).background(Panel,RoundedCornerShape(5.dp)).onGloballyPositioned{keyBounds=it.boundsInRoot()}
                                    .pointerInput(keyBounds,pianoBounds,start,span,chord,octave,duration,s){var point=Offset.Zero
                                        detectDragGesturesAfterLongPress(onDragStart={point=keyBounds.topLeft+it},onDragEnd={
                                            if(pianoBounds.contains(point)){val pos=start+((point.x-pianoBounds.left)/pianoBounds.width*span).toLong();vm.cursor=pos;addNote(d,pos)}
                                        }){change,delta->change.consume();point+=delta}}
                                    .clickable{addNote(d,vm.cursor)},contentAlignment=Alignment.Center){Text(label,color=Gold,fontSize=13.sp)}
                            }
                        }
                        val tick=floor(vm.cursor/s.beatFrames).toInt()
                        // Note under the cursor (anywhere inside its length) can be resized or removed
                        val here=s.noteAt(vm.cursor)
                        Row(verticalAlignment=Alignment.CenterVertically){Text(tr(R.string.ui_compas)+(tick/s.beats+1)+tr(R.string.ui_pulso_2)+(tick%s.beats+1),Modifier.weight(1f),color=Muted,fontSize=13.sp)
                            if(here!=null){
                                TextButton({vm.resizeNote(here,here.beats-1)},Modifier.semantics{contentDescription=tr(R.string.ui_acortar_nota_un_pulso)},enabled=here.beats>1){Text(tr(R.string.ui_symbol_3),fontSize=18.sp)}
                                Text(here.beats.toString()+tr(R.string.ui_p),color=Gold,fontSize=13.sp)
                                TextButton({vm.resizeNote(here,here.beats+1)},Modifier.semantics{contentDescription=tr(R.string.ui_alargar_nota_un_pulso)},enabled=here.beats<vm.noteLimit(here)){Text(tr(R.string.ui_symbol_4),fontSize=18.sp)}
                            }
                            Action(tr(R.string.ui_quitar_nota),{here?.let{n->vm.change(s.copy(notes=s.notes.filterNot{it==n}))}},here!=null)}
                    }
                }
                if(vm.track==6)Action(tr(R.string.ui_ajustar_metronomo),{dialog=PanelId.settings},vm.idle)
                if(vm.track==7&&vm.idle){
                    Text(s.base?.label?:tr(R.string.ui_acompanamiento),color=Ink)
                    Row{Action(if(s.base==null)tr(R.string.ui_importar_mp3_o_wav) else tr(R.string.ui_cambiar_base),importBase)
                        if(s.base!=null)Action(tr(R.string.ui_quitar),{vm.change(s.copy(base=null))})}
                    if(s.base!=null)Row(verticalAlignment=Alignment.CenterVertically){Checkbox(s.mix.baseExport,{vm.change(s.copy(mix=s.mix.copy(baseExport=it)))});Text(tr(R.string.ui_incluir_base_en_la_mezcla),color=Muted)}
                }
                if(vm.track!=6){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        val t=vm.track
                        val mute=if(t==7)s.mix.baseMute else s.muted[t]
                        Text(trackName(t),color=Aqua,fontSize=14.sp,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
                        IconAction(StudioIcons.Muted,tr(R.string.ui_silencio),
                            {if(t==7)vm.change(s.copy(mix=s.mix.copy(baseMute=!mute)))else vm.change(s.copy(muted=s.muted.toMutableList().also{it[t]=!mute}))},vm.idle,toggled=mute)
                        IconAction(StudioIcons.Solo,tr(R.string.ui_solo),{vm.toggleSolo()},vm.idle,toggled=s.mix.solo==t)
                        IconAction(StudioIcons.Volume,tr(R.string.track_volume),{dialog=PanelId.volume},vm.idle)
                        IconAction(StudioIcons.Mixer,tr(R.string.ui_mezclador),{dialog=PanelId.mixer},vm.idle)
                    }
                }
                if(vm.attenuation>0)Text(tr(R.string.ui_limitador_maestro_reduccion_maxima)+("%.1f dB".format(vm.attenuation/10.0)),color=Gold,fontSize=13.sp)
                if(vm.busy.isNotEmpty()){LinearProgressIndicator(Modifier.fillMaxWidth());Text(vm.busy,color=Muted)}
            }
        }
        if(vm.recording){
            Text(tr(R.string.guide_during,vm.takeLevel,vm.routeText),color=Muted,fontSize=13.sp,modifier=Modifier.padding(horizontal=12.dp))
            InputMeter(vm)
        }
        if(vm.guideReport.isNotBlank())GuideReport(vm)
        if(vm.leadRemaining>0)Text(tr(R.string.ui_entrada_en)+timeLabel(vm.leadRemaining),color=Gold,modifier=Modifier.padding(horizontal=12.dp))
        if(vm.track>=5)Text(tr(R.string.ui_para_grabar_selecciona_una_pista_de_voz),color=Muted,modifier=Modifier.padding(horizontal=12.dp),fontSize=13.sp)
        if(vm.idle){
            vm.clip?.let{c->
                Row(Modifier.fillMaxWidth().background(Panel).horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.SpaceEvenly){
                    IconAction(StudioIcons.Edit,tr(R.string.ui_editar),{dialog=PanelId.edit})
                    IconAction(StudioIcons.Cut,tr(R.string.ui_dividir),{vm.cut(2)})
                    IconAction(StudioIcons.Copy,tr(R.string.ui_duplicar),{vm.duplicate(c)})
                    IconAction(StudioIcons.Effects,tr(R.string.ui_efectos),{dialog=PanelId.effects})
                    IconAction(StudioIcons.Delete,tr(R.string.ui_eliminar),{
                        vm.cut(3);val after=vm.song
                        if(vm.clip==null)scope.launch{
                            val undo=snacks.showSnackbar(tr(R.string.clip_deleted),tr(R.string.ui_deshacer),duration=SnackbarDuration.Short)
                            // Only undo the deletion itself, never a later change.
                            if(undo==SnackbarResult.ActionPerformed&&vm.song==after)vm.undo()
                        }},tint=Coral)
                    ClipMore(c,fades,{fades=!fades},{dialog=it})
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(Panel).padding(start=8.dp,end=8.dp,top=4.dp,bottom=8.dp),
            horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
            IconAction(StudioIcons.ToStart,tr(R.string.ui_inicio),{vm.cursor=0;view.seek(0)},vm.idle)
            IconAction(StudioIcons.Loop,tr(R.string.loop_title),{if(s.loop.valid)vm.change(s.copy(loop=s.loop.copy(enabled=!s.loop.enabled)))else dialog=PanelId.loop},
                vm.idle,toggled=s.loop.enabled,onLongClick={dialog=PanelId.loop},longLabel=tr(R.string.loop_edit))
            val playLabel=tr(if(vm.playing)R.string.ui_detener else R.string.ui_reproducir)
            FilledTonalIconButton({if(vm.playing)vm.stop()else vm.start(false)},Modifier.size(56.dp),enabled=vm.busy.isEmpty()){
                Icon(if(vm.playing)StudioIcons.Stop else StudioIcons.Play,playLabel,Modifier.size(30.dp))}
            val recordLabel=tr(if(vm.recording)R.string.ui_finalizar_toma else R.string.ui_grabar).trimStart('●',' ')
            FilledIconButton({if(vm.recording)vm.stop()else onRecord(false)},Modifier.size(64.dp),enabled=vm.recording||(vm.idle&&vm.track<5),
                colors=IconButtonDefaults.filledIconButtonColors(containerColor=Coral,contentColor=Paper)){
                Icon(if(vm.recording)StudioIcons.Stop else StudioIcons.Record,recordLabel,Modifier.size(if(vm.recording)28.dp else 34.dp))}
            IconAction(StudioIcons.Mic,tr(R.string.ui_preparar_grabacion),{dialog=PanelId.prepare},vm.idle&&vm.track<5)
        }
    }
    SnackbarHost(snacks,Modifier.align(Alignment.BottomCenter).padding(bottom=100.dp))
    }
    if(vm.guideWarning.isNotEmpty())GuideWarning(vm)
    when(dialog){
        PanelId.prepare->PreparePanel(vm,{onRecord(true)}){vm.stopLevel();dialog=PanelId.none}
        PanelId.mixer->MixerPanel(vm){dialog=PanelId.none}
        PanelId.calibration->CalibrationPanel(vm){dialog=PanelId.none}
        PanelId.edit->vm.clip?.let{EditDialog(vm,it){dialog=PanelId.none}}?:run{LaunchedEffect(Unit){dialog=PanelId.none}}
        PanelId.settings->Settings(vm){dialog=PanelId.none}
        PanelId.effects->Effects(vm){dialog=PanelId.none}
        PanelId.exportAudio->ExportDialog(vm,{dialog=PanelId.none},save)
        PanelId.sessions->DialogPanel(tr(dialog.title),{dialog=PanelId.none}){vm.projects().forEach{(dir,name)->Action(name,{dialog=PanelId.none;vm.activate(dir)})}}
        PanelId.newSong,PanelId.rename->{var title by remember(dialog){mutableStateOf(if(dialog==PanelId.newSong)"" else s.name)}
            DialogPanel(tr(dialog.title),{dialog=PanelId.none}){OutlinedTextField(title,{title=it.take(80)},label={Text(tr(R.string.ui_nombre))},singleLine=true)
                Action(tr(R.string.ui_guardar),{if(dialog==PanelId.newSong)vm.newSong(title)else vm.change(s.copy(name=title.trim()));dialog=PanelId.none},title.isNotBlank())}}
        PanelId.help->HelpCenter({topicIndex=it;dialog=PanelId.topic}){dialog=PanelId.none}
        PanelId.licenses->DialogPanel(tr(dialog.title),{dialog=PanelId.none}){val ctx=androidx.compose.ui.platform.LocalContext.current
            val files=remember{ctx.assets.list("").orEmpty().filter{it.endsWith(".txt")}}
            var license by remember{mutableStateOf("")}
            if(license.isEmpty())files.forEach{f->Action(f.removeSuffix(".txt"),{license=f})}
            else{Action(tr(R.string.ui_volver),{license=""});Text(remember(license){ctx.assets.open(license).bufferedReader().use{it.readText()}},fontSize=12.sp)}}
        PanelId.guide,PanelId.topic->helpTopics.getOrNull(topicIndex)?.let{topic->
            HelpGuide(topic,{dialog=PanelId.none},back=if(dialog==PanelId.topic)({dialog=PanelId.help}) else null)
        }
        PanelId.loop->LoopPanel(vm,grid){dialog=PanelId.none}
        PanelId.passes->PassPanel(vm){dialog=PanelId.none}
        PanelId.cleanup->CleanupPanel(vm){dialog=PanelId.none}
        PanelId.deleteSession->DeleteSessionPanel(vm){dialog=PanelId.none}
        PanelId.backups->BackupPanel(vm,backups,chooseBackupFolder){dialog=PanelId.none}
        PanelId.volume->VolumePanel(vm){dialog=PanelId.none}
        PanelId.none,PanelId.importProject->Unit
    }
}

@Composable private fun ClipMore(clip:Clip,fades:Boolean,toggleHandles:()->Unit,open:(PanelId)->Unit){
    var expanded by remember{mutableStateOf(false)}
    Box{
        IconAction(StudioIcons.More,tr(R.string.take_more),{expanded=true})
        DropdownMenu(expanded,{expanded=false}){
            DropdownMenuItem({Text(tr(if(fades)R.string.trim_handles else R.string.fade_handles))},{expanded=false;toggleHandles()})
            if(clip.passes!=null)DropdownMenuItem({Text(tr(R.string.passes_title))},{expanded=false;open(PanelId.passes)})
        }
    }
}
