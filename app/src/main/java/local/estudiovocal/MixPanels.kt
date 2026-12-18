package local.estudiovocal

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlin.math.*

@Composable private fun NumberSlider(label:String,n:Int,range:IntRange,unit:String,apply:(Int)->Unit){
    var v by remember(n){mutableFloatStateOf(n.toFloat())}
    Text(tr(R.string.ui_slider_title,label)+v.roundToInt()+" "+unit)
    Slider(v,{v=it},modifier=Modifier.semantics{contentDescription=label;stateDescription=v.roundToInt().toString()+" "+unit},valueRange=range.first.toFloat()..range.last.toFloat(),onValueChangeFinished={apply(v.roundToInt())})
}
@Composable internal fun MixerPanel(vm:Studio,close:()->Unit){
    val s=vm.song;val m=s.mix;val t=vm.track
    DialogPanel(tr(R.string.ui_mezclador_2)+trackName(t),close){
        NumberSlider(if(t==7)tr(R.string.ui_balance) else tr(R.string.ui_paneo),m.pan[t],-100..100,""){vm.change(s.copy(mix=m.copy(pan=m.pan.setting(t,it))))}
        if(t<5){
            val names=listOf(tr(R.string.ui_voz_original),tr(R.string.ui_natural),tr(R.string.ui_presente),tr(R.string.ui_coro))
            Choice(tr(R.string.ui_cadena),names[m.preset[t]],names){vm.change(s.copy(mix=m.copy(preset=m.preset.setting(t,it))))}
            NumberSlider(tr(R.string.ui_envio_a_reverb),m.send[t],0..100,"%"){vm.change(s.copy(mix=m.copy(send=m.send.setting(t,it))))}
            Action(tr(R.string.ui_comparar_con_voz_original),{close();vm.compareVoice()},vm.clip!=null)
        }
        HorizontalDivider()
        NumberSlider(tr(R.string.ui_volumen_maestro),m.master/10,0..200,"%"){vm.change(s.copy(mix=m.copy(master=it*10)))}
        Text(tr(R.string.ui_limitador_estereo_activo_techo_de_muestra_1_dbfs))
    }
}
@Composable internal fun CalibrationPanel(vm:Studio,close:()->Unit){
    val ctx=LocalContext.current;var byTap by remember{mutableStateOf(false)}
    val grant=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){if(it)vm.beginCalibration(byTap)else vm.say(tr(R.string.ui_se_necesita_el_microfono_para_identificar_la_ruta_de))}
    fun start(tap:Boolean){byTap=tap;if(ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)vm.beginCalibration(tap)else grant.launch(Manifest.permission.RECORD_AUDIO)}
    DialogPanel(tr(R.string.ui_calibrar_audio),{vm.cancelCalibration();close()}){
        if(vm.routeText.isNotBlank())Text(vm.routeText)
        if(vm.calibrationInfo.isNotBlank()){
            Text(vm.calibrationInfo)
            Action(tr(R.string.calibration_clear),vm::clearCalibration,vm.idle)
        }
        Text(tr(R.string.calibration_hint))
        if(!vm.calibrating){
            Text(tr(R.string.ui_para_la_medicion_automatica_acerca_el_microfono_al_altavoz))
            Action(tr(R.string.ui_medir_con_el_microfono),{start(false)},vm.idle)
            Text(tr(R.string.ui_con_bluetooth_tambien_puedes_estimar_el_ajuste_tocando_ocho))
            Action(tr(R.string.ui_calibrar_por_toques),{start(true)},vm.idle)
        }else if(vm.tapsMode){Button(onClick=vm::tapBeat,modifier=Modifier.fillMaxWidth()){Text(tr(R.string.ui_marcar_pulso)+vm.taps+"/8")}}
        else{LinearProgressIndicator();Text(tr(R.string.ui_escuchando_senales))}
        if(vm.message.isNotBlank())Text(vm.message)
    }
}
