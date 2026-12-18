package local.estudiovocal

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Help content: onboarding guides (1st and 2nd launch) and help center topics
internal class HelpStep(private val titleId:Int,private val bodyId:Int){
    val title get()=tr(titleId)
    val body get()=tr(bodyId)
}
internal class HelpTopic(val titleId:Int,private val summaryId:Int,val steps:List<HelpStep>){
    val name get()=tr(titleId)
    val summary get()=tr(summaryId)
}

internal val helpTopics=listOf(
    HelpTopic(R.string.ui_primeros_pasos,R.string.ui_grabar_escuchar_y_exportar_tu_primera_sesion,listOf(
        HelpStep(R.string.ui_tu_estudio_en_el_telefono,R.string.ui_cada_sesion_tiene_ocho_carriles_voz_1_a_voz),
        HelpStep(R.string.ui_elige_tempo_y_tonalidad,R.string.ui_toca_el_compas_y_tempo_por_ejemplo_4_4),
        HelpStep(R.string.ui_importa_tu_base_opcional,R.string.ui_si_cantas_sobre_un_instrumental_toca_el_carril_base),
        HelpStep(R.string.ui_usa_audifonos_y_calibra,R.string.ui_con_el_altavoz_el_microfono_capta_el_click_y),
        HelpStep(R.string.ui_preparar_grabacion,R.string.ui_en_una_pista_de_voz_abre_preparar_grabacion_comprueba),
        HelpStep(R.string.ui_graba_una_toma,R.string.ui_toca_un_carril_de_voz_en_el_punto_donde),
        HelpStep(R.string.ui_escucha_y_corrige,R.string.help_listen),
        HelpStep(R.string.ui_exporta_y_vuelve_aqui,R.string.help_export)
    )),
    HelpTopic(R.string.ui_editar_y_recortar,R.string.ui_seleccionar_recortar_dividir_mover_y_ajustar_tomas,listOf(
        HelpStep(R.string.ui_selecciona_una_toma,R.string.ui_toca_la_toma_dentro_de_su_carril_se_resalta),
        HelpStep(R.string.ui_navega_por_la_linea_de_tiempo,R.string.ui_desliza_horizontalmente_para_ver_otro_tramo_pellizca_con_dos),
        HelpStep(R.string.ui_recorta_o_divide,R.string.ui_en_editar_mueve_el_control_punto_de_corte_o),
        HelpStep(R.string.ui_mueve_una_toma,R.string.ui_en_editar_escribe_el_nuevo_inicio_en_inicio_en),
        HelpStep(R.string.help_loop,R.string.help_loop_body),
        HelpStep(R.string.ui_ajusta_volumen_y_ganancia,R.string.ui_el_control_deslizante_bajo_los_carriles_cambia_el_volumen),
        HelpStep(R.string.ui_escucha_sola_o_elimina,R.string.help_solo)
    )),
    HelpTopic(R.string.ui_efectos_mezcla_y_piano,R.string.ui_limpiar_y_afinar_crear_armonias_mezclar_y_escribir_acordes,listOf(
        HelpStep(R.string.ui_edita_en_el_carril,R.string.ui_manten_pulsada_una_toma_y_arrastrala_a_otro_punto),
        HelpStep(R.string.ui_limpia_y_afina,R.string.ui_selecciona_una_toma_y_abre_efectos_intensidad_controla_cuanto),
        HelpStep(R.string.ui_crea_armonias,R.string.ui_elige_un_intervalo_en_armonia_y_toca_crear_voz),
        HelpStep(R.string.ui_recupera_la_voz_original,R.string.ui_los_efectos_no_borran_tu_grabacion_en_editar_aparece),
        HelpStep(R.string.ui_mezcla_las_voces,R.string.help_mix),
        HelpStep(R.string.ui_escribe_notas_y_acordes,R.string.ui_toca_el_carril_piano_y_elige_notas_o_acordes),
        HelpStep(R.string.ui_alarga_o_acorta_notas,R.string.ui_arrastra_hacia_los_lados_una_nota_del_carril_piano),
        HelpStep(R.string.ui_los_acordes_guian_las_armonias,R.string.ui_cuando_hay_acordes_en_el_carril_piano_las_armonias)
    )),
    HelpTopic(R.string.ui_exportar_respaldo_y_latencia,R.string.ui_guardar_archivos_copiar_el_proyecto_y_corregir_el_retraso,listOf(
        HelpStep(R.string.ui_exporta_audio,R.string.ui_en_exportar_elige_mp3_o_wav_la_mezcla_completa),
        HelpStep(R.string.ui_guarda_una_copia_del_proyecto,R.string.help_backup),
        HelpStep(R.string.ui_prepara_la_entrada,R.string.ui_en_una_pista_de_voz_abre_preparar_grabacion_comprueba),
        HelpStep(R.string.ui_calibra_el_retraso,R.string.ui_en_calibrar_audio_medir_con_el_microfono_emite_senales),
        HelpStep(R.string.ui_ajuste_fino_manual,R.string.ui_si_las_tomas_aun_quedan_corridas_respecto_al_click),
        HelpStep(R.string.ui_organiza_tus_sesiones,R.string.ui_en_sesiones_abres_creas_o_cambias_el_nombre_de)
    ))
)

// Tracks which automatic guides were already shown (0 = none, 1 = basics, 2 = editing)
internal object HelpProgress{
    private const val KEY="guias_vistas"
    private fun prefs(ctx:Context)=ctx.getSharedPreferences("ayuda",Context.MODE_PRIVATE)
    fun pending(ctx:Context):Int=when(prefs(ctx).getInt(KEY,0)){0->0;1->1;else->-1}
    fun done(ctx:Context,topic:Int){
        val p=prefs(ctx);if(topic+1>p.getInt(KEY,0))p.edit().putInt(KEY,topic+1).apply()
    }
}

// Step-by-step guide dialog; back is set when opened from the help center
@Composable internal fun HelpGuide(topic:HelpTopic,close:()->Unit,back:(()->Unit)?=null){
    var index by rememberSaveable(topic.titleId){mutableIntStateOf(0)}
    val total=topic.steps.size;val step=topic.steps[index.coerceIn(0,total-1)];val last=index>=total-1
    AlertDialog(onDismissRequest=close,
        title={Text(topic.name,Modifier.semantics{heading()})},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(tr(R.string.ui_guide_progress,index+1,total),fontSize=13.sp,color=MaterialTheme.colorScheme.secondary)
            LinearProgressIndicator(progress={(index+1f)/total},modifier=Modifier.fillMaxWidth())
            Column(Modifier.semantics{liveRegion=LiveRegionMode.Polite},verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text(step.title,Modifier.semantics{heading()},fontWeight=FontWeight.SemiBold,fontSize=17.sp)
                Text(step.body,fontSize=15.sp,lineHeight=22.sp)
            }
        }},
        confirmButton={TextButton(onClick={if(last)close() else index++}){Text(if(last)tr(R.string.ui_entendido) else tr(R.string.ui_siguiente))}},
        dismissButton={Row{
            if(index>0)TextButton(onClick={index--}){Text(tr(R.string.ui_anterior))}
            else if(back!=null)TextButton(onClick=back){Text(tr(R.string.ui_temas))}
            if(!last)TextButton(onClick=close){Text(if(back==null)tr(R.string.ui_omitir) else tr(R.string.ui_cerrar))}
        }})
}

// Help center: list of topics, always reachable from the header
@Composable internal fun HelpCenter(open:(Int)->Unit,close:()->Unit){
    DialogPanel(tr(R.string.ui_ayuda),close){
        Text(tr(R.string.ui_elige_un_tema_para_ver_la_guia_paso_a),fontSize=14.sp)
        helpTopics.forEachIndexed{i,t->
            Column(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable(onClickLabel=tr(R.string.ui_abrir_guia),role=Role.Button){open(i)}.padding(vertical=6.dp)){
                Text(t.name,color=MaterialTheme.colorScheme.primary,fontWeight=FontWeight.SemiBold)
                Text(t.summary,fontSize=13.sp)
            }
        }
        HorizontalDivider()
        Text(tr(R.string.ui_consejo_la_linea_roja_es_el_cursor_grabar_y),fontSize=13.sp)
    }
}
