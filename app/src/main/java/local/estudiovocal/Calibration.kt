package local.estudiovocal

import android.content.Context
import android.media.*
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

data class AudioRoute(val key:String,val label:String,val bluetooth:Boolean,val ids:Set<Int>,val speaker:Boolean=false)
internal fun isSpeaker(type:Int)=type==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER||
    type==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE||type==AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
class Routes(ctx:Context,removed:(Set<Int>)->Unit){
    private val manager=ctx.getSystemService(AudioManager::class.java)
    private val prefs=ctx.getSharedPreferences("calibracion-rutas",0)
    init{manager.registerAudioDeviceCallback(object:AudioDeviceCallback(){
        override fun onAudioDevicesRemoved(devices:Array<out AudioDeviceInfo>){removed(devices.map{it.id}.toSet())}
    },Handler(Looper.getMainLooper()))}
    fun output():AudioDeviceInfo?{
        val id=Native.status(5).toInt()
        return manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).find{it.id==id}
    }
    fun active():AudioRoute?{
        val devices=manager.getDevices(AudioManager.GET_DEVICES_ALL)
        val input=devices.find{it.id==Native.status(4).toInt()&&it.isSource}?:return null
        val output=devices.find{it.id==Native.status(5).toInt()&&it.isSink}?:return null
        fun key(d:AudioDeviceInfo)=listOf(d.type,d.productName,d.address).joinToString("|")
        fun name(d:AudioDeviceInfo)=when(d.type){15->tr(R.string.ui_microfono_interno);2->tr(R.string.ui_altavoz);3,4->tr(R.string.ui_audifonos_con_cable);7,8,26,27->tr(R.string.ui_bluetooth);else->d.productName.toString()}
        return AudioRoute(key(input)+" → "+key(output),name(input)+" → "+name(output),output.type in listOf(7,8,26,27),setOf(input.id,output.id),isSpeaker(output.type))
    }
    fun offset(r:AudioRoute?)=if(r==null)0 else prefs.getInt(r.key,0)
    fun save(r:AudioRoute,ms:Int){prefs.edit().putInt(r.key,ms).apply()}
    fun clear(r:AudioRoute){prefs.edit().remove(r.key).apply()}
}
internal data class CalibrationResult(val adjustment:Int,val accepted:Int,val spread:Int)
internal fun stableCalibration(values:List<Double>,byTap:Boolean):CalibrationResult{
    val required=if(byTap)5 else 3
    val tolerance=if(byTap)45.0 else 8.0
    val error=if(byTap)R.string.ui_los_toques_son_irregulares_repite_la_prueba else R.string.ui_las_mediciones_varian_demasiado_repite_en_un_lugar_tranquilo
    require(values.size>=required){tr(error)}
    fun median(sorted:List<Double>)=(sorted[(sorted.size-1)/2]+sorted[sorted.size/2])/2
    val center=median(values.sorted())
    val good=values.filter{abs(it-center)<tolerance}.sorted()
    require(good.size>=required){tr(error)}
    return CalibrationResult(-median(good).roundToInt(),good.size,(good.last()-good.first()).roundToInt())
}
object AcousticTest {
    val pulses=intArrayOf(24000,54240,89280,129120,170400)
    fun measure(file:File,delta:Long)=inspect(file,delta).adjustment
    internal fun inspect(file:File,delta:Long):CalibrationResult{
        val count=checkWave(file).coerceAtMost(6L*RATE).toInt()
        val data=ByteArray(count*2);RandomAccessFile(file,"r").use{it.seek(44);it.readFully(data)}
        val buf=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val samples=FloatArray(count/4){buf.getShort(it*8).toFloat()}
        val reference=FloatArray(240){val j=it*4;val t=j.toDouble()/RATE;(sin(2*PI*(500*t+25000*t*t))*sin(PI*j/960)).toFloat()}
        val energy=reference.sumOf{it.toDouble()*it};val residual=mutableListOf<Double>()
        for(pulse in pulses){val predicted=((pulse-delta)/4).toInt()
            val a=max(0,predicted-960);val b=min(samples.size-reference.size,predicted+6600)
            var best=.48;var winner=-1
            for(at in a..b){var dot=0.0;var power=0.0
                for(i in reference.indices){val x=samples[at+i];dot+=x*reference[i];power+=x*x}
                val score=abs(dot)/sqrt(max(energy*power,1.0))
                if(score>best&&power>240*64){best=score;winner=at}
            }
            if(winner>=0)residual.add((winner*4+delta-pulse)/48.0)
        }
        require(residual.size>=3){tr(R.string.ui_el_microfono_no_distinguio_tres_senales_acerca_el_altavoz)}
        return stableCalibration(residual,false)
    }
}
