package local.estudiovocal

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable internal fun ExportDialog(vm:Studio,close:()->Unit,save:(ExportSpec)->Unit){
    var format by rememberSaveable{mutableStateOf(ExportFormat.MP3)}
    var stem by rememberSaveable{mutableIntStateOf(-1)}
    var stereo by rememberSaveable{mutableStateOf(true)}
    var high by rememberSaveable{mutableStateOf(true)}
    var streaming by rememberSaveable{mutableStateOf(false)}
    val rates=if(stereo)listOf(192,256) else listOf(128,160)
    val options=ExportOptions(if(stereo)2 else 1,if(high)rates.last() else rates.first(),streaming)
    val song=vm.song
    val sources=remember(song){listOf(-1)+exportTracks.filter{song.hasPart(it)}}
    val spec=ExportSpec(format,if(stem in sources)stem else -1,options)
    val issue=remember(song,spec){spec.problem(song)}
    val type=if(spec.project)"ZIP" else format.name
    StudioDialog(tr(R.string.ui_exportar),close,tr(R.string.export_save,type),StudioIcons.Folder,
        enabled=issue==null && vm.idle,apply={save(spec)}){
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            FormatSelector(format){format=it}
            val hint=when(format){
                ExportFormat.MP3->R.string.export_mp3_help
                ExportFormat.WAV->R.string.export_wav_help
                ExportFormat.PROJECT->R.string.export_zip_help
            }
            Text(tr(hint),color=Muted,fontSize=14.sp,lineHeight=19.sp)
        }
        if(!spec.project){
            SourceSelector(sources,spec.stem){stem=it}
            OptionPair(tr(R.string.export_channels),listOf(tr(R.string.ui_estereo),tr(R.string.ui_mono)),!stereo){stereo=!it}
            if(format==ExportFormat.MP3)
                OptionPair(tr(R.string.export_quality),rates.map{tr(R.string.ui_bitrate,it)},high){high=it}
            Row(Modifier.fillMaxWidth().toggleable(streaming,role=Role.Switch,onValueChange={streaming=it}),
                verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f).padding(end=6.dp)){
                    Text(tr(R.string.ui_normalizar_para_streaming),color=Ink,fontSize=15.sp,lineHeight=19.sp,fontWeight=FontWeight.Medium)
                    Text(tr(R.string.export_target),color=Muted,fontSize=13.sp,lineHeight=18.sp)
                }
                Switch(streaming,null)
            }
        }
        HorizontalDivider(color=Grid)
        if(issue!=null)Text(tr(issue),color=Gold,fontSize=14.sp,lineHeight=19.sp)
        else FilePreview(song,spec)
    }
}

@Composable private fun FormatSelector(format:ExportFormat,choose:(ExportFormat)->Unit){
    ToolSelector(listOf("MP3","WAV",tr(R.string.export_project)),
        listOf(StudioIcons.Music,StudioIcons.Wave,StudioIcons.Folder),format.ordinal){choose(ExportFormat.entries[it])}
}

@Composable private fun SourceSelector(sources:List<Int>,stem:Int,choose:(Int)->Unit){
    var expanded by remember{mutableStateOf(false)}
    fun name(t:Int)=if(t<0)tr(R.string.ui_mezcla_completa) else trackName(t)
    Box{
        Row(Modifier.fillMaxWidth().heightIn(min=50.dp).clip(RoundedCornerShape(12.dp))
            .border(1.dp,Grid,RoundedCornerShape(12.dp)).clickable(enabled=sources.size>1,role=Role.Button){expanded=true}
            .padding(horizontal=12.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
            Icon(StudioIcons.Mixer,null,Modifier.size(20.dp),tint=Aqua)
            Text(name(stem),Modifier.weight(1f).padding(horizontal=10.dp),color=Ink,fontWeight=FontWeight.Medium,fontSize=15.sp)
            if(sources.size>1)Icon(StudioIcons.Down,null,tint=Muted)
        }
        DropdownMenu(expanded,{expanded=false}){
            for(t in sources)DropdownMenuItem(text={Text(name(t),color=if(t==stem)Aqua else Ink)},
                trailingIcon={if(t==stem)Icon(StudioIcons.Check,null,tint=Aqua)},
                onClick={expanded=false;choose(t)})
        }
    }
}

@Composable private fun OptionPair(title:String,labels:List<String>,second:Boolean,select:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text(title,Modifier.weight(1f),fontSize=15.sp,color=Ink,fontWeight=FontWeight.Medium)
        Row(Modifier.weight(2.55f).clip(RoundedCornerShape(12.dp)).background(Panel).padding(3.dp).selectableGroup()){
            labels.forEachIndexed{i,label->
                val chosen=(i==1)==second
                val shape=RoundedCornerShape(10.dp)
                Box(Modifier.weight(1f).heightIn(min=42.dp).clip(shape)
                    .then(if(chosen)Modifier.background(Paper).border(1.dp,Aqua,shape) else Modifier)
                    .selectable(chosen,role=Role.RadioButton){select(i==1)},contentAlignment=Alignment.Center){
                    Text(label,color=if(chosen)Aqua else Muted,fontSize=14.sp,fontWeight=if(chosen)FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}

@Composable private fun FilePreview(song:Song,spec:ExportSpec){
    val frames=remember(song,spec){spec.duration(song)}
    val tracks=remember(song,spec){spec.tracks(song)}
    val bytes=spec.bytes(frames)
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
        if(spec.project)Icon(StudioIcons.Folder,null,Modifier.size(34.dp),tint=Aqua)
        else ArrangementPreview(song,tracks,frames)
        Column{
            Text(spec.fileName(song),color=Ink,fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.SemiBold,
                maxLines=2,overflow=TextOverflow.Ellipsis)
            Text(if(bytes==null)tr(R.string.ui_proyecto_editable) else timeLabel(frames)+"  ·  ≈ "+sizeLabel(bytes),
                color=Muted,fontSize=14.sp,lineHeight=19.sp)
        }
    }
}

// Show the actual clip positions, including gaps, without decoding or reading audio on the UI thread.
@Composable private fun ArrangementPreview(song:Song,tracks:List<Int>,frames:Long){
    val voice=Aqua
    val keys=Gold
    val backing=Muted
    Canvas(Modifier.size(68.dp,44.dp).clip(RoundedCornerShape(8.dp)).background(Panel).padding(6.dp)){
        val step=size.height/tracks.size
        val height=minOf(9.dp.toPx(),step*.74f)
        for((i,t) in tracks.withIndex()){
            fun block(from:Long,to:Long){
                val x=size.width*from/frames
                val width=(size.width*(to-from)/frames).coerceAtLeast(1f)
                drawRect(when(t){5->keys;7->backing;else->voice},Offset(x,i*step+(step-height)/2),Size(width,height))
            }
            when(t){
                5->song.notes.forEach{block(song.frame(it.bar,it.beat),song.frame(it.bar,it.beat+it.beats))}
                7->song.base?.let{block(0,it.frames)}
                else->song.clips.filter{it.track==t && it.gain>0}.forEach{block(it.at,it.at+it.length)}
            }
        }
    }
}
