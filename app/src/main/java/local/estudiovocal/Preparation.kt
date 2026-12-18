package local.estudiovocal

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.toggleable
import java.util.Locale
import kotlin.math.*

@Composable internal fun InputMeter(vm:Studio){
    val db=if(vm.level>0)20*log10(vm.level/32768.0) else -90.0
    val value=if(db<=-90)tr(R.string.ui_dbfs) else String.format(Locale.getDefault(),"%.1f dBFS",db)
    Column(Modifier.fillMaxWidth().padding(horizontal=12.dp)){
        Text(tr(R.string.ui_entrada)+value,color=if(vm.saturated)Coral else Ink)
        LinearProgressIndicator(progress={((db+60)/60).toFloat().coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth().semantics{contentDescription=tr(R.string.ui_nivel_de_entrada);stateDescription=value})
        if(vm.saturated)Text(tr(R.string.ui_saturacion_detectada_alejate_un_poco_del_microfono),color=Coral)
    }
}
@Composable internal fun PreparePanel(vm:Studio,test:()->Unit,close:()->Unit){
    DialogPanel(tr(R.string.ui_preparar_grabacion),close){
        Text(tr(R.string.guide_level,vm.guideLevel),style=MaterialTheme.typography.titleMedium)
        Slider(value=vm.guideLevel.toFloat(),onValueChange={vm.configureGuide(it.roundToInt(),vm.reduceEcho)},
            valueRange=0f..100f,steps=19,enabled=vm.idle,
            modifier=Modifier.semantics{contentDescription=tr(R.string.guide_control);stateDescription=tr(R.string.guide_level,vm.guideLevel)})
        Text(tr(R.string.guide_help),style=MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth().toggleable(value=vm.reduceEcho,enabled=vm.idle,role=Role.Checkbox,
            onValueChange={vm.configureGuide(vm.guideLevel,it)}).heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
            Checkbox(vm.reduceEcho,null)
            Text(tr(R.string.guide_protect),Modifier.padding(start=8.dp))
        }
        Text(tr(R.string.guide_protect_help,speakerLimit),style=MaterialTheme.typography.bodyMedium)
        HorizontalDivider()
        Row(verticalAlignment=Alignment.CenterVertically){
            Checkbox(vm.countIn,{vm.setPreparation(it,vm.preRoll)},enabled=vm.song.meter!=0,modifier=Modifier.semantics{contentDescription=tr(R.string.ui_cuenta_previa_de_un_compas)})
            Text(tr(R.string.ui_cuenta_previa_de_un_compas))
        }
        if(vm.song.meter==0)Text(tr(R.string.ui_elige_un_compas_para_activar_la_cuenta_previa))
        val options=listOf(0,2,4,6)
        Choice(tr(R.string.ui_preescucha),vm.preRoll.toString()+tr(R.string.ui_s),options.map{it.toString()+tr(R.string.ui_s)}){vm.setPreparation(vm.countIn,options[it])}
        Text(tr(R.string.ui_escucha_el_tramo_anterior_al_cursor_la_toma_empieza))
        Action(if(vm.testingLevel)tr(R.string.ui_finalizar_prueba) else tr(R.string.ui_probar_nivel),{if(vm.testingLevel)vm.stopLevel() else test()},vm.idle||vm.testingLevel)
        if(vm.testingLevel)InputMeter(vm)
        Row(verticalAlignment=Alignment.CenterVertically){
            Checkbox(vm.spoken,vm::configureSpeech,modifier=Modifier.semantics{contentDescription=tr(R.string.ui_avisos_hablados)})
            Text(tr(R.string.ui_avisos_hablados))
        }
        Text(tr(R.string.ui_voz_con_audifonos))
    }
}

@Composable internal fun GuideWarning(vm:Studio){
    val percent=guideVolume(vm.guideLevel,vm.reduceEcho,false)
    DialogPanel(tr(R.string.guide_warning_title),vm::cancelRouteCheck){
        Text(vm.guideWarning)
        Text(tr(if(vm.reduceEcho)R.string.guide_prompt_protected else R.string.guide_prompt_plain,percent))
        Spacer(Modifier.height(4.dp))
        Button({vm.acceptGuide(false)},Modifier.fillMaxWidth()){Text(tr(R.string.guide_continue,percent))}
        OutlinedButton({vm.acceptGuide(true)},Modifier.fillMaxWidth()){Text(tr(R.string.guide_silent))}
    }
}

@Composable internal fun GuideReport(vm:Studio){
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
        Text(vm.guideReport,Modifier.weight(1f).semantics{liveRegion=LiveRegionMode.Polite},
            color=Ink,style=MaterialTheme.typography.bodySmall)
        Action(tr(R.string.ui_cerrar),vm::dismissReport)
    }
}
