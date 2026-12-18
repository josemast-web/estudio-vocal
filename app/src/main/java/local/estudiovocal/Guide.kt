package local.estudiovocal

import java.io.File

internal const val speakerLimit = 30
internal fun guideVolume(level:Int,protected:Boolean,mute:Boolean)=when{
    mute->0
    protected->level.coerceIn(0,speakerLimit)
    else->level.coerceIn(0,100)
}

internal fun Song.hasGuide(countIn:Boolean):Boolean{
    if(mix.master==0)return false
    val only=mix.solo
    fun audible(t:Int)=only==-1||only==t
    return (meter!=0&&(countIn||(click&&audible(6))))||
        clips.any{audible(it.track)&&!muted[it.track]&&volumes[it.track]>0&&it.gain>0}||
        (meter!=0&&audible(5)&&notes.isNotEmpty()&&!muted[5]&&volumes[5]>0)||
        (audible(7)&&base!=null&&!mix.baseMute&&mix.baseVolume>0)
}

internal data class GuidePlan(val at:Long,val lead:Long,val count:Long,val loop:LoopRegion?,val volume:Int,val protect:Boolean){
    // Native still holds the exact pre-take mix. Do not prepare the new song until
    // this finishes, otherwise the microphone would be compared with itself.
    fun inspect(source:File,output:File?,delta:Long):Int{
        val frames=checkWave(source)
        val result=Native.checkGuide(source.path,output?.path.orEmpty(),frames,at,lead,count,
            loop?.a?:0,loop?.b?:0,volume,delta)
        if(result==2)check(output!=null&&checkWave(output)==frames)
        return result
    }
}
