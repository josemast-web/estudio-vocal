package local.estudiovocal

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.*

@Composable internal fun Settings(vm:Studio,close:()->Unit){
    val s=vm.song;var bpm by remember{mutableStateOf(s.bpm.toString())};var adjust by remember{mutableStateOf(s.latency.toString())}
    val meters=listOf(0,3,4,6)
    DialogPanel(tr(R.string.ui_ajustes_musicales),close){
        Choice(tr(R.string.ui_compas_2),meterName(s.meter),meters.map(::meterName)){vm.meter(meters[it])}
        OutlinedTextField(bpm,{bpm=it.take(3)},label={Text(if(s.meter==6)tr(R.string.ui_bpm_negra_con_puntillo) else tr(R.string.ui_bpm_negra))},singleLine=true)
        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Checkbox(s.click,{vm.change(s.copy(click=it))},enabled=s.meter!=0);Text(tr(R.string.ui_click_durante_la_sesion))}
        Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){
            Choice("",s.rootNames[s.root],s.rootNames){vm.change(s.copy(root=it))}
            Choice("",if(s.minor)tr(R.string.ui_menor_natural) else tr(R.string.ui_mayor),listOf(tr(R.string.ui_mayor),tr(R.string.ui_menor_natural))){vm.change(s.copy(minor=it==1))}
        }
        OutlinedTextField(adjust,{adjust=it.take(4)},label={Text(tr(R.string.ui_ajuste_de_futuras_tomas_ms))},supportingText={Text(tr(R.string.ui_un_valor_negativo_adelanta_la_toma))},singleLine=true)
        val tempo=bpm.toIntOrNull();val ms=adjust.toIntOrNull()
        Action(tr(R.string.ui_aplicar_tempo_y_ajuste),{vm.change(vm.song.copy(bpm=tempo!!,latency=ms!!));close()},tempo!=null&&tempo in 30..300&&ms!=null&&ms in -500..500)
    }
}
@Composable internal fun EditDialog(vm:Studio,c:Clip,close:()->Unit){
    var pos by remember(c.id){mutableDoubleStateOf((vm.cursor-c.at).toDouble().coerceIn(0.0,c.length.toDouble()))}
    var gain by remember(c.id,c.gain){mutableFloatStateOf((20*log10(max(.001,c.gain/1000.0))).toFloat().coerceIn(-40f,30f))}
    var move by remember(c.id){mutableStateOf((c.at/48).toString())}
    DialogPanel(tr(R.string.ui_editar_toma),close){
        Text(trackName(c.track)+" · "+timeLabel(c.length))
        Text(tr(R.string.ui_punto_de_corte)+timeLabel(pos.toLong()))
        Slider(pos.toFloat(),{pos=it.toDouble();vm.cursor=c.at+pos.toLong()},modifier=Modifier.semantics{contentDescription=tr(R.string.ui_punto_de_corte_2);stateDescription=timeLabel(pos.toLong())},valueRange=0f..c.length.toFloat())
        Row{Action(tr(R.string.ui_10_ms),{pos=max(0.0,pos-480);vm.cursor=c.at+pos.toLong()});Action(tr(R.string.ui_10_ms_2),{pos=min(c.length.toDouble(),pos+480);vm.cursor=c.at+pos.toLong()})}
        Action(tr(R.string.ui_recortar_antes_del_cursor),{vm.cut(0);close()});Action(tr(R.string.ui_recortar_despues_del_cursor),{vm.cut(1);close()})
        Action(tr(R.string.ui_dividir_aqui),{vm.cut(2);close()})
        HorizontalDivider()
        Text(tr(R.string.ui_ganancia)+("%.1f dB".format(gain)))
        Slider(gain,{gain=it},modifier=Modifier.semantics{contentDescription=tr(R.string.ui_ganancia_de_toma);stateDescription="%.1f dB".format(gain)},valueRange=-40f..30f,onValueChangeFinished={vm.edit(c.copy(gain=(1000*10.0.pow(gain/20.0)).roundToInt()))})
        Action(tr(R.string.ui_normalizar_a_1_dbfs),{close();vm.normalize()})
        Action(tr(R.string.ui_escuchar_pista_sola),{close();vm.cursor=c.at;vm.start(false,c.track)})
        if(c.dryFile.isNotEmpty())Action(tr(R.string.ui_restaurar_voz_original),{vm.edit(c.copy(file=c.dryFile,offset=c.dryOffset,dryFile="",dryOffset=0,label=tr(R.string.ui_toma_original)));close()})
        Action(tr(R.string.ui_fundidos_de_20_ms),{vm.edit(c.copy(fadeIn=min(c.length/2,960L),fadeOut=min(c.length/2,960L)));close()})
        OutlinedTextField(move,{move=it.take(9)},singleLine=true,label={Text(tr(R.string.ui_inicio_en_la_sesion_ms))})
        Action(tr(R.string.ui_mover_toma),{vm.edit(c.copy(at=move.toLong()*48));vm.cursor=move.toLong()*48;close()},move.toLongOrNull() in 0L..30_000_000L)
        Action(tr(R.string.ui_eliminar_toma),{vm.cut(3);close()})
    }
}
