package local.estudiovocal

import org.json.JSONArray
import kotlin.math.max
import kotlin.math.min

internal const val minimumLoop = 480L // One native mixer block at 48 kHz.
data class LoopRegion(val a:Long=0,val b:Long=0,val enabled:Boolean=false){
    val valid get() = a in 0..lastFrame && b in a+minimumLoop..lastFrame
    fun json()=JSONArray(listOf(a,b,enabled))
    companion object {
        fun read(j:JSONArray?):LoopRegion {
            if(j==null)return LoopRegion()
            val region=LoopRegion(j.getLong(0),j.getLong(1),j.getBoolean(2))
            require(region.a in 0..lastFrame && region.b in 0..lastFrame && (!region.enabled || region.valid))
            return region
        }
    }
}

// One immutable recording contains every pass. Only the selected window enters the mix.
data class Passes(val file:String,val period:Long,val total:Long,val delay:Long,val picked:Int){
    val first get()=max(0L,Math.floorDiv(delay,period)).toInt()
    val last get()=Math.floorDiv(total+delay-1,period).toInt()
    fun offset(i:Int)=max(0L,i*period-delay)
    fun length(i:Int)=min(total,(i+1L)*period-delay)-offset(i)
    fun inset(i:Int)=max(0L,delay-i*period)
    fun json()=JSONArray(listOf(file,period,total,delay,picked))
    fun choose(c:Clip,i:Int):Clip {
        require(i in first..last)
        val anchor=c.at-inset(picked)-(if(c.dryFile.isEmpty())c.offset else c.dryOffset)+offset(picked)
        return c.copy(file=file,at=(anchor+inset(i)).coerceIn(0,lastFrame),offset=offset(i),length=length(i),
            fadeIn=0,fadeOut=0,dryFile="",dryOffset=0,gain=c.dryGain?:c.gain,dryGain=null,passes=copy(picked=i))
    }
    companion object {
        fun read(j:JSONArray?):Passes?=j?.let{
            Passes(it.getString(0),it.getLong(1),it.getLong(2),it.getLong(3),it.getInt(4)).apply{
                require(file.matches(Regex("[0-9a-f-]{36}\\.wav")) && period in minimumLoop..lastFrame &&
                    total in 1..lastFrame && delay in -200000L..200000L && picked in first..last)
            }
        }
    }
}
internal fun loopTake(file:String,track:Int,region:LoopRegion,frames:Long,delay:Long):Clip?{
    val passes=Passes(file,region.b-region.a,frames,delay,0)
    if(passes.last<passes.first)return null
    val last=passes.last
    val index=if(last>passes.first && passes.length(last)<passes.period && passes.length(last-1)==passes.period)last-1 else last
    return Clip(file=file,track=track,at=region.a+passes.inset(index),offset=passes.offset(index),
        length=passes.length(index),passes=passes.copy(picked=index))
}
