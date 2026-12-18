package local.estudiovocal

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private val degrees=listOf("I","II","III","IV","V","VI","VII")
internal fun beatCount(beats:Int)=if(beats==1)tr(R.string.one_beat) else tr(R.string.ui_beat_count,beats)

@Composable internal fun ChordPanel(vm:Studio,lane:Rect,start:Long,span:Long){
    val song=vm.song
    var octave by rememberSaveable{mutableIntStateOf(4)}
    var duration by rememberSaveable{mutableIntStateOf(1)}
    val length=duration.coerceAtMost(song.beats)
    val here=song.noteAt(vm.cursor)
    val tick=(vm.cursor/song.beatFrames+1.0/song.beatFrames).toInt()
    fun place(degree:Int,position:Long){
        if(!vm.idle)return
        val at=(position/song.beatFrames).roundToInt().coerceIn(0,1000*song.beats-1)
        vm.placeChord(at/song.beats,at%song.beats,degree,octave,length)
        vm.cursor=song.frame(at/song.beats,at%song.beats)
    }
    HorizontalDivider(color=Grid)
    Column(Modifier.fillMaxWidth().padding(horizontal=8.dp)){
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Text(tr(R.string.ui_acordes),color=Gold,fontSize=17.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(start=4.dp))
            Choice(tr(R.string.ui_oct),octave.toString(),(2..6).map{it.toString()}){octave=it+2}
            Choice(tr(R.string.chord_new),beatCount(length),(1..song.beats).map(::beatCount)){duration=it+1}
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp)){
            for(d in 0..6){
                var keyBounds by remember{mutableStateOf(Rect.Zero)}
                val label=song.chordName(d)
                val active=here?.chord==true && here.degree==d
                val ink=if(active)Paper else Gold
                Column(Modifier.weight(1f).heightIn(min=54.dp).clip(RoundedCornerShape(9.dp))
                    .background(if(active)Gold else Gold.copy(alpha=.12f))
                    .onGloballyPositioned{keyBounds=it.boundsInRoot()}
                    .pointerInput(keyBounds,lane,start,span,octave,length,song){
                        var point=Offset.Zero
                        detectDragGesturesAfterLongPress(onDragStart={point=keyBounds.topLeft+it},onDragEnd={
                            if(lane.contains(point))place(d,start+((point.x-lane.left)/lane.width*span).toLong())
                        }){change,delta->change.consume();point+=delta}
                    }
                    .clickable(role=Role.Button,onClickLabel=tr(R.string.place_chord)){place(d,vm.cursor)},
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                    Text(degrees[d],color=ink,fontSize=11.sp,lineHeight=14.sp)
                    Text(label,color=ink,fontWeight=FontWeight.Bold,fontSize=if(label.length>3)13.sp else 15.sp,lineHeight=20.sp)
                }
            }
        }
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
            Text(tr(R.string.ui_compas)+(tick/song.beats+1)+tr(R.string.ui_pulso_2)+(tick%song.beats+1),
                Modifier.weight(1f).padding(start=4.dp),color=Muted,fontSize=13.sp,lineHeight=16.sp)
            if(here!=null){
                StepButton(false,here.beats>1){vm.resizeNote(here,here.beats-1)}
                Text(beatCount(here.beats),color=Gold,fontSize=13.sp)
                StepButton(true,here.beats<vm.noteLimit(here)){vm.resizeNote(here,here.beats+1)}
                IconAction(StudioIcons.Delete,tr(if(here.chord)R.string.remove_chord else R.string.ui_quitar_nota),
                    {vm.change(song.copy(notes=song.notes-here))},tint=Coral)
            }else Text(tr(R.string.chord_tap),color=Gold,fontSize=13.sp,modifier=Modifier.padding(end=4.dp))
        }
    }
}

@Composable private fun StepButton(increase:Boolean,enabled:Boolean,onClick:()->Unit){
    IconButton(onClick,enabled=enabled,modifier=Modifier.semantics{
        contentDescription=tr(if(increase)R.string.ui_alargar_un_pulso else R.string.ui_acortar_un_pulso)
    }){Text(if(increase)"+" else "−",fontSize=22.sp)}
}
