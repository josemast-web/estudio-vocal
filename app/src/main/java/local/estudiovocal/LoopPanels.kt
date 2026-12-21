package local.estudiovocal

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.*

@Composable internal fun TimeRuler(song:Song,view:Viewport,gutter:Dp,onSeek:(Long)->Unit){
    val start=view.start;val span=view.span(song)
    val seek by rememberUpdatedState(onSeek)
    val unit=if(song.meter==0)RATE.toDouble() else song.beats*song.beatFrames
    Row(Modifier.fillMaxWidth().background(Panel)){
        Text(tr(if(song.meter==0)R.string.ruler_seconds else R.string.ruler_bars),Modifier.width(gutter).padding(start=5.dp),color=Muted,fontSize=12.sp)
        BoxWithConstraints(Modifier.weight(1f).clipToBounds().heightIn(min=32.dp).pointerInput(start,span){
            detectTapGestures{p->seek((start+p.x/size.width.toDouble().coerceAtLeast(1.0)*span).roundToLong().coerceIn(0,lastFrame))}
        }){
            val width=maxWidth
            val first=ceil(start/unit-0.00001).toLong().coerceAtLeast(0)
            val last=floor((start+span)/unit+0.00001).toLong()
            val stride=ceil(span/unit*32.dp.value/width.value.coerceAtLeast(1f)).toInt().coerceAtLeast(1)
            for(i in first..last)if(i%stride==0L){
                val x=width*((i*unit-start)/span).toFloat()
                Text((if(song.meter==0)i else i+1).toString(),Modifier.offset(x=x).padding(start=2.dp),color=Ink,fontSize=12.sp,maxLines=1)
            }
            if(song.loop.valid)for((position,label) in listOf(song.loop.a to "A",song.loop.b to "B")){
                if(position in start..start+span)Text(label,Modifier.align(Alignment.BottomStart).offset(x=(width*((position-start).toFloat()/span)).coerceAtMost((width-12.dp).coerceAtLeast(0.dp))).background(Panel),color=Gold,fontSize=10.sp,maxLines=1)
            }
        }
    }
}

@Composable internal fun LoopPanel(vm:Studio,grid:Int,close:()->Unit){
    val song=vm.song;val saved=song.loop
    val bar=if(song.meter==0)RATE.toLong() else song.frame(1)
    val cursor=snapFrame(vm.cursor,song,grid)
    val initial=cursor.coerceAtMost(lastFrame-bar)
    val region=if(saved.valid)saved else LoopRegion(initial,initial+bar)
    DialogPanel(tr(R.string.loop_title),close){
        Text(tr(R.string.loop_guide))
        Text(tr(R.string.loop_range,timeLabel(region.a),timeLabel(region.b)),color=Gold)
        Action(tr(R.string.loop_set_a),{
            val a=cursor.coerceAtMost(lastFrame-minimumLoop)
            vm.change(song.copy(loop=region.copy(a=a,b=if(region.b>=a+minimumLoop)region.b else (a+bar).coerceAtMost(lastFrame))));close()
        })
        Action(tr(R.string.loop_set_b),{vm.change(song.copy(loop=region.copy(b=cursor)));close()},cursor>=region.a+minimumLoop)
        Action(tr(if(saved.enabled)R.string.loop_disable else R.string.loop_enable),{vm.change(song.copy(loop=region.copy(enabled=!saved.enabled)));close()})
    }
}

@Composable internal fun PassPanel(vm:Studio,close:()->Unit){
    val c=vm.clip?:return;val p=c.passes?:return
    var number by remember(c.id,p.picked){mutableStateOf((p.picked-p.first+1).toString())}
    val count=p.last-p.first+1;val pick=number.toIntOrNull()?.takeIf{it in 1..count}?.let{it+p.first-1}
    DialogPanel(tr(R.string.passes_title),close){
        Text(tr(R.string.pass_guide))
        Text(tr(R.string.pass_active,p.picked-p.first+1,count),color=Gold)
        OutlinedTextField(number,{number=it.filter(Char::isDigit).take(8)},singleLine=true,label={Text(tr(R.string.pass_number))},
            keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Number))
        Row{Action(tr(R.string.ui_anterior),{number=(pick!!-p.first).toString()},pick!=null&&pick>p.first)
            Action(tr(R.string.ui_siguiente),{number=(pick!!-p.first+2).toString()},pick!=null&&pick<p.last)}
        if(pick!=null)Text(timeLabel(p.length(pick)))
        Action(tr(R.string.pass_use),{vm.edit(p.choose(c,pick!!));close()},pick!=null&&pick!=p.picked)
    }
}
@Composable internal fun VolumePanel(vm:Studio,settings:()->Unit,close:()->Unit){
    val s=vm.song;val t=vm.track
    val value=s.volume(t)
    var gain by remember(value,t){mutableFloatStateOf(value.toFloat())}
    DialogPanel(tr(R.string.track_volume),close){
        Text(trackName(t)+" · "+(gain/10).roundToInt()+" %")
        if(s.linked(t)){
            Text(tr(R.string.link_percent,s.mix.voiceReduction))
            Action(tr(R.string.ui_ajustes_musicales),settings)
        }else Slider(gain,{gain=it},Modifier.semantics{contentDescription=tr(R.string.ui_volumen)+trackName(t);stateDescription=(gain/10).roundToInt().toString()+" %"},valueRange=0f..2000f,
            onValueChangeFinished={if(t==7)vm.change(s.copy(mix=s.mix.copy(baseVolume=gain.roundToInt())))else if(t in s.volumes.indices)vm.change(s.copy(volumes=s.volumes.setting(t,gain.roundToInt())))})
    }
}
