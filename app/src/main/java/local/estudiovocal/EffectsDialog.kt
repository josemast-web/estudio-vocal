package local.estudiovocal

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private enum class Effect { CLEAN,TUNE,HARMONY }

@Composable internal fun Effects(vm:Studio,close:()->Unit){
    val clip=vm.clip
    if(clip==null){LaunchedEffect(Unit){close()};return}
    val song=vm.song
    val free=remember(song,clip){song.freeVoiceTracks(clip)}
    var effect by rememberSaveable{mutableStateOf(Effect.CLEAN)}
    var noise by rememberSaveable{mutableFloatStateOf(.45f)}
    var tuning by rememberSaveable{mutableFloatStateOf(.45f)}
    var method by rememberSaveable{mutableIntStateOf(0)}
    var interval by rememberSaveable{mutableIntStateOf(0)}
    var lower by rememberSaveable{mutableStateOf(false)}
    var fill by rememberSaveable{mutableStateOf(false)}
    val steps=listOf(2,4,7)[interval]*(if(lower)-1 else 1)
    val multiple=fill && free.size>1
    val comparing=vm.busy.isNotEmpty()
    val label=when(effect){
        Effect.CLEAN->tr(R.string.ui_reducir_ruido)
        Effect.TUNE->tr(R.string.fx_tune_apply,song.keySymbol)
        Effect.HARMONY->when{
            multiple->tr(R.string.fx_create_many,free.size)
            else->tr(R.string.fx_create_one)
        }
    }
    val active=vm.idle && (effect!=Effect.HARMONY || free.isNotEmpty())
    val dismiss={if(comparing)vm.cancelComparison();close()}
    StudioDialog(tr(R.string.ui_efectos_vocales),dismiss,label,
        if(effect==Effect.HARMONY)StudioIcons.Voices else StudioIcons.Check,active,apply={
            close()
            when(effect){
                Effect.CLEAN->vm.process(if(method==0)0 else 2,0,noise)
                Effect.TUNE->vm.process(1,0,tuning)
                Effect.HARMONY->if(multiple)vm.fillHarmonies() else vm.process(1,steps,1f)
            }
        }){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Icon(StudioIcons.Mic,null,Modifier.size(18.dp),tint=Aqua)
            Text(trackName(clip.track)+"  ·  "+timeLabel(clip.length),Modifier.weight(1f),color=Muted,fontSize=14.sp)
            Text(song.keySymbol+" · "+tr(if(song.minor)R.string.ui_menor_natural else R.string.ui_mayor),
                color=Aqua,fontSize=14.sp,fontWeight=FontWeight.SemiBold)
        }
        ToolSelector(listOf(tr(R.string.fx_clean),tr(R.string.fx_tune),tr(R.string.ui_armonia)),
            listOf(StudioIcons.Effects,StudioIcons.Tuning,StudioIcons.Voices),effect.ordinal,enabled=!comparing){
            effect=Effect.entries[it]
        }
        when(effect){
            Effect.CLEAN->{
                Hint(tr(R.string.fx_clean_help))
                Options(tr(R.string.fx_method),listOf(tr(R.string.ui_clasica),tr(R.string.ui_rnnoise_0_2)),method,!comparing){method=it}
                Strength(noise,!comparing){noise=it}
                OutlinedButton({if(comparing)vm.cancelComparison() else vm.compareVoice(true,noise)},
                    Modifier.fillMaxWidth().heightIn(min=48.dp),shape=RoundedCornerShape(12.dp)){
                    Icon(if(comparing)StudioIcons.Stop else StudioIcons.Solo,null,Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr(if(comparing)R.string.fx_stop_compare else R.string.fx_compare))
                }
                if(comparing){
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(vm.busy,Modifier.semantics{liveRegion=LiveRegionMode.Polite},color=Aqua,fontSize=14.sp)
                }else Hint(tr(R.string.fx_compare_hint))
            }
            Effect.TUNE->{
                Hint(tr(R.string.fx_tune_help,song.keySymbol))
                Row(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(12.dp)).padding(12.dp),
                    horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                    (0..6).forEach{d->Text(song.noteName(d),color=if(d==0)Aqua else Ink,fontSize=16.sp,
                        fontWeight=if(d==0)FontWeight.Bold else FontWeight.Medium)}
                }
                Strength(tuning,true){tuning=it}
                Hint(tr(R.string.fx_key_hint))
            }
            Effect.HARMONY->{
                if(free.isEmpty()){
                    Text(tr(R.string.fx_no_space),color=Gold,fontSize=15.sp)
                }else{
                    val guided=song.meter!=0 && song.notes.any{n->n.chord &&
                        song.frame(n.bar,n.beat)<clip.at+clip.length && song.frame(n.bar,n.beat+n.beats)>clip.at}
                    Hint(tr(if(guided)R.string.fx_follow_chords else R.string.fx_follow_key,song.keySymbol))
                    if(free.size>1)Options(tr(R.string.fx_backing),listOf(tr(R.string.fx_one),tr(R.string.fx_all,free.size)),
                        if(multiple)1 else 0){fill=it==1}
                    if(!multiple){
                        Options(tr(R.string.fx_interval),listOf(tr(R.string.fx_third),tr(R.string.fx_fifth),tr(R.string.fx_octave)),interval){interval=it}
                        Options(tr(R.string.fx_direction),listOf(tr(R.string.fx_higher),tr(R.string.fx_lower)),if(lower)1 else 0){lower=it==1}
                    }
                    Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(12.dp)).padding(12.dp),
                        verticalArrangement=Arrangement.spacedBy(6.dp)){
                        val destinations=if(multiple)free else free.take(1)
                        destinations.forEachIndexed{i,t->
                            val step=if(multiple)harmonySteps[i] else steps
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                Text(trackName(t),color=Aqua,fontSize=14.sp,fontWeight=FontWeight.Bold)
                                Text(intervalLabel(step),color=Ink,fontSize=14.sp)
                            }
                        }
                    }
                }
            }
        }
        if(!comparing && (effect!=Effect.HARMONY || free.isNotEmpty())){
            HorizontalDivider(color=Grid)
            Hint(tr(if(effect==Effect.HARMONY)R.string.fx_keep else R.string.fx_restore))
        }
    }
}

private fun intervalLabel(step:Int)=tr(when(step){
    2->R.string.ui_tercera_superior
    -2->R.string.ui_tercera_inferior
    4->R.string.ui_quinta_superior
    -4->R.string.ui_quinta_inferior
    7->R.string.ui_octava_superior
    else->R.string.ui_octava_inferior
})

@Composable private fun Hint(label:String){
    Text(label,color=Muted,fontSize=14.sp,lineHeight=19.sp)
}

@Composable private fun Strength(value:Float,enabled:Boolean,change:(Float)->Unit){
    val amount=(value*100).roundToInt().toString()+" %"
    Column{
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            Text(tr(R.string.ui_intensidad).trim(),color=Ink,fontWeight=FontWeight.SemiBold,fontSize=15.sp)
            Text(amount,color=Aqua,fontWeight=FontWeight.Bold,fontSize=15.sp)
        }
        Slider(value,change,enabled=enabled,valueRange=.05f..1f,modifier=Modifier.semantics{
            contentDescription=tr(R.string.ui_intensidad_del_efecto)
            stateDescription=amount
        })
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            Text(tr(R.string.fx_subtle),color=Muted,fontSize=13.sp)
            Text(tr(R.string.fx_strong),color=Muted,fontSize=13.sp)
        }
    }
}

@Composable private fun Options(title:String,labels:List<String>,index:Int,enabled:Boolean=true,choose:(Int)->Unit){
    Column(verticalArrangement=Arrangement.spacedBy(5.dp)){
        Text(title,color=Ink,fontSize=15.sp,fontWeight=FontWeight.SemiBold)
        val shape=RoundedCornerShape(10.dp)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(12.dp)).background(Panel)
            .padding(3.dp).selectableGroup()){
            labels.forEachIndexed{i,label->
                val selected=i==index
                Box(Modifier.weight(1f).fillMaxHeight().heightIn(min=44.dp).clip(shape)
                    .then(if(selected)Modifier.background(Paper).border(1.dp,Aqua,shape) else Modifier)
                    .selectable(selected,enabled=enabled,role=Role.RadioButton){choose(i)}.padding(5.dp),
                    contentAlignment=Alignment.Center){
                    Text(label,color=if(selected)Aqua else Muted,fontSize=14.sp,lineHeight=18.sp,
                        fontWeight=if(selected)FontWeight.Bold else FontWeight.Medium,textAlign=TextAlign.Center)
                }
            }
        }
    }
}
