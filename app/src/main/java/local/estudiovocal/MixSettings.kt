package local.estudiovocal
import org.json.JSONArray
import org.json.JSONObject

data class BaseTrack(val file:String,val frames:Long,val label:String){
    fun json()=JSONObject().put("file",file).put("frames",frames).put("label",label)
    companion object{fun read(o:JSONObject)=BaseTrack(o.getString("file"),o.getLong("frames"),o.getString("label").take(100)).also{
        require(it.file.matches(Regex("[0-9a-f-]{36}\\.wav"))&&it.frames in 1..1_073_741_800L)
    }}
}
data class MixSettings(val pan:List<Int> = List(8){0},val preset:List<Int> = List(8){0},val send:List<Int> = List(8){0},
    val master:Int=1000,val baseVolume:Int=1000,val baseMute:Boolean=false,val baseExport:Boolean=true,val solo:Int=-1,
    val linkedVoices:Boolean=true,val voiceReduction:Int=20){
    fun packed()=(0..7).flatMap{listOf(pan[it].toLong(),preset[it].toLong(),send[it].toLong())}.toLongArray()
    fun json()=JSONObject().put("pan",JSONArray(pan)).put("preset",JSONArray(preset)).put("send",JSONArray(send))
        .put("master",master).put("baseVolume",baseVolume).put("baseMute",baseMute).put("baseExport",baseExport).put("solo",solo)
        .put("linkedVoices",linkedVoices).put("voiceReduction",voiceReduction)
    companion object{fun read(o:JSONObject?):MixSettings{
        if(o==null)return MixSettings()
        fun list(key:String,min:Int,max:Int)=List(8){o.optJSONArray(key)?.optInt(it,0)?.coerceIn(min,max)?:0}
        return MixSettings(list("pan",-100,100),list("preset",0,3),list("send",0,100),o.optInt("master",1000).coerceIn(0,2000),
            o.optInt("baseVolume",1000).coerceIn(0,2000),o.optBoolean("baseMute"),o.optBoolean("baseExport",true),o.optInt("solo",-1).coerceIn(-1,7),
            o.optBoolean("linkedVoices",true),o.optInt("voiceReduction",20).coerceIn(0,100))
    }}
}
data class ExportOptions(val channels:Int=2,val bitrate:Int=256,val streaming:Boolean=false)
fun List<Int>.setting(index:Int,value:Int)=toMutableList().also{it[index]=value}
