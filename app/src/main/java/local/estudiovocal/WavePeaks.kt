package local.estudiovocal
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

object WavePeaks{
    private const val step=128
    @Synchronized fun index(wav:File,channels:Int):File{
        val size=(wav.length()-44)/(channels*2);val target=File(wav.parentFile,wav.name+".peaks")
        if(target.exists()&&target.length()==4*((size+step-1)/step))return target
        val tmp=File.createTempFile("picos-",".tmp",wav.parentFile)
        try{wav.inputStream().buffered(65536).use{input->DataInputStream(input).readFully(ByteArray(44));DataOutputStream(tmp.outputStream().buffered()).use{out->
            val bytes=ByteArray(step*channels*2);val data=DataInputStream(input);var left=size
            while(left>0){val count=min(left,step.toLong()).toInt()*channels;data.readFully(bytes,0,count*2)
                val buf=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);var low=32767;var high=-32768
                repeat(count){val v=buf.short.toInt();low=min(low,v);high=max(high,v)};out.writeShort(low);out.writeShort(high);left-=count/channels}
        }};if(!tmp.renameTo(target))error(tr(R.string.ui_no_se_pudo_guardar_la_forma_de_onda));return target}finally{tmp.delete()}
    }
    fun view(wav:File,start:Long,length:Long,channels:Int):List<Pair<Float,Float>> {
        val cache=index(wav,channels)
        val total=(wav.length()-44)/(2*channels)
        val limit=(start+length).coerceIn(0,total)
        val begin=start.coerceIn(0,limit)
        if(begin==limit)return List(100){0f to 0f}
        return RandomAccessFile(wav,"r").use { audio ->
            cache.inputStream().buffered(32768).use { raw ->
                val peaks=DataInputStream(raw)
                var nextBlock=(begin+step-1)/step
                var skip=nextBlock*4
                while(skip>0){val count=peaks.skip(skip);if(count==0L)break;skip-=count}
                val bytes=ByteArray(2*step*channels)
                val edge=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                List(100){i ->
                    val first=begin+(limit-begin)*i/100
                    val end=max(first+1,begin+(limit-begin)*(i+1)/100).coerceAtMost(limit)
                    var low=0;var high=0;var frame=first
                    fun readSamples(until:Long){
                        val count=(until-frame).toInt()*channels
                        if(count<=0)return
                        audio.seek(44+2*channels*frame)
                        audio.readFully(bytes,0,count*2);edge.rewind()
                        repeat(count){val value=edge.short.toInt();low=min(low,value);high=max(high,value)}
                        frame=until
                    }
                    readSamples(min(end,((frame+step-1)/step)*step))
                    while(frame+step<=end){
                        val block=frame/step
                        while(nextBlock<block){peaks.readInt();nextBlock++}
                        low=min(low,peaks.readShort().toInt());high=max(high,peaks.readShort().toInt())
                        nextBlock++;frame+=step
                    }
                    readSamples(end)
                    low/32768f to high/32768f
                }
            }
        }
    }
}
