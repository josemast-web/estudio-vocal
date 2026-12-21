package local.estudiovocal

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable private fun SettingSwitch(title:String,value:Boolean,enabled:Boolean=true,change:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth().toggleable(value,enabled,Role.Switch,onValueChange=change).heightIn(min=48.dp),
        verticalAlignment=Alignment.CenterVertically){
        Text(title,Modifier.weight(1f),color=if(enabled)Ink else Muted)
        Switch(value,null,enabled=enabled)
    }
}

@Composable private fun TempoControl(bpm:String,meter:Int,update:(String)->Unit){
    val tempo=bpm.toIntOrNull()?:0
    val valid=tempo in 30..300
    val taps=remember{ArrayDeque<Long>()}
    val unit=tr(if(meter==6)R.string.ui_bpm_negra_con_puntillo else R.string.ui_bpm_negra)
    Column(Modifier.fillMaxWidth().background(Panel,RoundedCornerShape(16.dp)).padding(12.dp),
        horizontalAlignment=Alignment.CenterHorizontally){
        Text(unit,color=Muted,style=MaterialTheme.typography.labelLarge)
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            FilledTonalIconButton({update((tempo-1).toString())},enabled=valid&&tempo>30,
                modifier=Modifier.semantics{contentDescription=tr(R.string.tempo_less)}){Text("−",fontSize=24.sp)}
            OutlinedTextField(bpm,{update(it.filter(Char::isDigit).take(3))},
                Modifier.weight(1f).semantics{contentDescription=unit},singleLine=true,isError=!valid,
                textStyle=MaterialTheme.typography.headlineMedium.copy(textAlign=TextAlign.Center,fontWeight=FontWeight.Bold),
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            FilledTonalIconButton({update((tempo+1).toString())},enabled=valid&&tempo<300,
                modifier=Modifier.semantics{contentDescription=tr(R.string.tempo_more)}){Text("+",fontSize=24.sp)}
        }
        if(!valid)Text(tr(R.string.tempo_range),color=Coral)
        Slider(tempo.coerceIn(30,300).toFloat(),{update(it.roundToInt().toString())},valueRange=30f..300f,
            modifier=Modifier.semantics{contentDescription=unit})
        OutlinedButton({
            val now=SystemClock.elapsedRealtime()
            if(taps.isNotEmpty() && now-taps.last()>2100)taps.clear()
            taps.addLast(now)
            if(taps.size>5)taps.removeFirst()
            if(taps.size>=2 && now>taps.first()){
                update((60000.0*(taps.size-1)/(now-taps.first())).roundToInt().coerceIn(30,300).toString())
            }
        },Modifier.fillMaxWidth()){Text(tr(R.string.tempo_tap))}
    }
}

@Composable internal fun Settings(vm:Studio,close:()->Unit){
    val s=vm.song
    var bpm by rememberSaveable{mutableStateOf(s.bpm.toString())}
    var meter by rememberSaveable{mutableIntStateOf(s.meter)}
    var click by rememberSaveable{mutableStateOf(s.click)}
    var count by rememberSaveable{mutableStateOf(vm.countIn)}
    var root by rememberSaveable{mutableIntStateOf(s.root)}
    var minor by rememberSaveable{mutableStateOf(s.minor)}
    var adjust by rememberSaveable{mutableStateOf(s.latency.toString())}
    var link by rememberSaveable{mutableStateOf(s.mix.linkedVoices)}
    var reduction by rememberSaveable{mutableIntStateOf(s.mix.voiceReduction)}
    val tempo=if(meter==0)s.bpm else bpm.toIntOrNull()
    val ms=adjust.toIntOrNull()
    val metered=meter!=0
    StudioDialog(tr(R.string.ui_ajustes_musicales),close,tr(R.string.settings_save),StudioIcons.Check,
        vm.idle && tempo in 30..300 && ms in -500..500,{
            vm.applySettings(s.copy(bpm=tempo!!,meter=meter,click=click,root=root,minor=minor,latency=ms!!,
                mix=s.mix.copy(linkedVoices=link,voiceReduction=reduction)),count)
            close()
        }){
        Text(tr(R.string.ui_compas_2),style=MaterialTheme.typography.titleMedium,color=Ink)
        Row(Modifier.fillMaxWidth().selectableGroup(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
            for(m in listOf(3,4,6,0)){
                val active=meter==m
                Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if(active)Aqua else Panel)
                    .selectable(active,role=Role.RadioButton){meter=m}.heightIn(min=48.dp),contentAlignment=Alignment.Center){
                    Text(meterName(m),color=if(active)Paper else Ink,fontWeight=FontWeight.Bold)
                }
            }
        }
        if(metered)TempoControl(bpm,meter){bpm=it}
        else Text(tr(R.string.ui_elige_un_compas_para_activar_la_cuenta_previa),color=Muted)
        Column{
            SettingSwitch(tr(R.string.ui_click_durante_la_sesion),click,metered){click=it}
            SettingSwitch(tr(R.string.ui_cuenta_previa_de_un_compas),count,metered){count=it}
            if(metered && count)Text(tr(R.string.count_hint,meter),color=Muted,style=MaterialTheme.typography.bodySmall)
        }
        HorizontalDivider()
        val roots=s.copy(minor=minor).rootNames
        val modes=listOf(tr(R.string.ui_mayor),tr(R.string.ui_menor_natural))
        Text(tr(R.string.key_title),style=MaterialTheme.typography.titleMedium,color=Ink)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Choice("",roots[root],roots){root=it}
            Choice("",modes[if(minor)1 else 0],modes){minor=it==1}
        }
        HorizontalDivider()
        Column{
            SettingSwitch(tr(R.string.link_voices),link){link=it}
            if(link){
                Text(tr(R.string.link_percent,reduction),color=Aqua,fontWeight=FontWeight.SemiBold)
                Slider(reduction.toFloat(),{reduction=it.roundToInt()},valueRange=0f..100f,
                    modifier=Modifier.semantics{contentDescription=tr(R.string.link_voices);stateDescription=tr(R.string.link_percent,reduction)})
            }
            Text(tr(R.string.link_hint),color=Muted,style=MaterialTheme.typography.bodySmall)
        }
        OutlinedTextField(adjust,{adjust=it.take(4)},Modifier.fillMaxWidth(),singleLine=true,
            label={Text(tr(R.string.ui_ajuste_de_futuras_tomas_ms))},isError=ms !in -500..500,
            supportingText={Text(tr(R.string.ui_un_valor_negativo_adelanta_la_toma))})
    }
}
