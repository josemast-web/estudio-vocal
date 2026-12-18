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
            Choice("",noteNames[s.root],noteNames){vm.change(s.copy(root=it))}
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
@Composable internal fun Effects(vm:Studio,close:()->Unit){
    var strength by remember{mutableFloatStateOf(.45f)};var interval by remember{mutableIntStateOf(0)}
    val intervals=listOf(2,-2,4,-4,7,-7);val labels=listOf(tr(R.string.ui_tercera_superior),tr(R.string.ui_tercera_inferior),tr(R.string.ui_quinta_superior),tr(R.string.ui_quinta_inferior),tr(R.string.ui_octava_superior),tr(R.string.ui_octava_inferior))
    DialogPanel(tr(R.string.ui_efectos_vocales),close){
        Text(tr(R.string.ui_intensidad)+(strength*100).roundToInt()+tr(R.string.ui_symbol_5))
        Slider(strength,{strength=it},modifier=Modifier.semantics{contentDescription=tr(R.string.ui_intensidad_del_efecto);stateDescription=(strength*100).roundToInt().toString()+tr(R.string.ui_symbol_5)},valueRange=.05f..1f)
        var model by remember{mutableIntStateOf(0)}
        Choice(tr(R.string.ui_limpieza),listOf(tr(R.string.ui_clasica),tr(R.string.ui_rnnoise_0_2))[model],listOf(tr(R.string.ui_clasica),tr(R.string.ui_rnnoise_0_2))){model=it}
        Action(tr(R.string.ui_escuchar_clasica_y_0_2),{close();vm.compareVoice(true,strength)})
        Action(tr(R.string.ui_reducir_ruido),{close();vm.process(if(model==0)0 else 2,0,strength)})
        Action(tr(R.string.ui_afinar_en)+noteNames[vm.song.root]+if(vm.song.minor)tr(R.string.ui_menor) else tr(R.string.ui_mayor_2),{close();vm.process(1,0,strength)})
        HorizontalDivider()
        Choice(tr(R.string.ui_armonia),labels[interval],labels){interval=it}
        Action(tr(R.string.ui_crear_voz_en_otra_pista),{close();vm.process(1,intervals[interval],1f)})
        Action(tr(R.string.ui_armonizar_todas_las_pistas_libres),{close();vm.fillHarmonies()})
        Text(tr(R.string.ui_la_nueva_voz_sigue_la_tonalidad_y_los_acordes))
    }
}
@Composable internal fun ExportDialog(vm:Studio,close:()->Unit,save:(String,Int,ExportOptions)->Unit){
    var format by remember{mutableIntStateOf(0)};var channel by remember{mutableIntStateOf(2)}
    var index by remember{mutableIntStateOf(0)};var bitrate by remember{mutableIntStateOf(256)};var streaming by remember{mutableStateOf(false)}
    val kinds=listOf("mp3","wav","proyecto");val names=listOf(tr(R.string.ui_mp3),tr(R.string.ui_wav_48_khz),tr(R.string.ui_proyecto_editable))
    val stems=listOf(-1,0,1,2,3,4,5,7);val tracks=listOf(tr(R.string.ui_mezcla_completa))+stems.drop(1).map(::trackName)
    DialogPanel(tr(R.string.ui_exportar),close){
        Choice("",names[format],names){format=it}
        if(format!=2){
            Choice("",tracks[index],tracks){index=it}
            Choice("",if(channel==2)tr(R.string.ui_estereo) else tr(R.string.ui_mono),listOf(tr(R.string.ui_estereo),tr(R.string.ui_mono))){channel=if(it==0)2 else 1;bitrate=if(channel==2)256 else 160}
            val rates=if(channel==2)listOf(192,256)else listOf(128,160)
            if(format==0)Choice(tr(R.string.ui_mp3),tr(R.string.ui_bitrate,bitrate),rates.map{tr(R.string.ui_bitrate,it)}){bitrate=rates[it]}
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){Checkbox(streaming,{streaming=it});Text(tr(R.string.ui_normalizar_para_streaming))}
            if(streaming)Text(tr(R.string.ui_objetivo_14_lufs_el_techo_de_1_dbtp_tiene))
        }else Text(tr(R.string.ui_incluye_voces_base_piano_y_ajustes_de_mezcla))
        Action(tr(R.string.ui_elegir_destino),{close();save(kinds[format],stems[index],ExportOptions(channel,bitrate,streaming))},format==2||vm.song.duration(stems[index],true)>0)
    }
}
