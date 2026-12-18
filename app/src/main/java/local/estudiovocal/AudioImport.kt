package local.estudiovocal

import android.content.Context
import android.media.*
import android.net.Uri
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

object AudioImport {
    fun decode(ctx:Context,uri:Uri,target:File):Long{
        val raw=File.createTempFile("pcm-",".tmp",ctx.cacheDir)
        val extractor=MediaExtractor()
        try{
            if(uri.scheme=="file")extractor.setDataSource(requireNotNull(uri.path)) else extractor.setDataSource(ctx,uri,null)
            val track=(0 until extractor.trackCount).firstOrNull{extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true}
                ?:error(tr(R.string.ui_el_archivo_no_contiene_una_pista_de_audio_compatible))
            extractor.selectTrack(track)
            val fmt=extractor.getTrackFormat(track);val mime=fmt.getString(MediaFormat.KEY_MIME)!!
            val rate=raw.outputStream().buffered(65536).use{out->
                if(mime=="audio/raw"){
                    val buf=ByteBuffer.allocateDirect(1024*1024).order(ByteOrder.LITTLE_ENDIAN)
                    while(true){buf.clear();val n=extractor.readSampleData(buf,0);if(n<0)break
                        buf.position(0);buf.limit(n);pcm(buf,fmt,out);extractor.advance()}
                    fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                }else decompress(extractor,fmt,mime,out)
            }
            return Native.resample(raw.path,target.path,rate)
        }catch(e:Exception){target.delete();throw e}finally{extractor.release();raw.delete()}
    }
    private fun decompress(ex:MediaExtractor,fmt:MediaFormat,mime:String,out:OutputStream):Int{
        val codec=MediaCodec.createDecoderByType(mime);var started=false
        try{
            fmt.setInteger(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_16BIT)
            codec.configure(fmt,null,null,0);codec.start();started=true
            var format=fmt;var inputDone=false;val info=MediaCodec.BufferInfo()
            while(true){
                if(!inputDone){val index=codec.dequeueInputBuffer(10000)
                    if(index>=0){val b=codec.getInputBuffer(index)!!;b.clear();val n=ex.readSampleData(b,0)
                        if(n<0){codec.queueInputBuffer(index,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputDone=true}
                        else{codec.queueInputBuffer(index,0,n,ex.sampleTime,0);ex.advance()}}}
                val i=codec.dequeueOutputBuffer(info,10000)
                if(i==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){val next=codec.outputFormat
                    require(format===fmt||next.getInteger(MediaFormat.KEY_SAMPLE_RATE)==format.getInteger(MediaFormat.KEY_SAMPLE_RATE)){tr(R.string.ui_la_frecuencia_cambia_dentro_del_archivo)};format=next}
                if(i>=0){if(info.size>0){val data=codec.getOutputBuffer(i)!!.order(ByteOrder.LITTLE_ENDIAN);data.position(info.offset);data.limit(info.offset+info.size);pcm(data,format,out)}
                    codec.releaseOutputBuffer(i,false);if(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0)break}
            }
            return format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        }finally{try{if(started)codec.stop()}finally{codec.release()}}
    }
    private fun pcm(input:ByteBuffer,fmt:MediaFormat,out:OutputStream){
        val channels=fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);require(channels in 1..2){tr(R.string.ui_importa_un_archivo_mono_o_estereo)}
        val enc=if(fmt.containsKey(MediaFormat.KEY_PCM_ENCODING))fmt.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
        fun sample():Int=when(enc){
            AudioFormat.ENCODING_PCM_16BIT->input.short.toInt()
            AudioFormat.ENCODING_PCM_FLOAT->(input.float.coerceIn(-1f,1f)*32767).roundToInt()
            AudioFormat.ENCODING_PCM_8BIT->((input.get().toInt() and 255)-128)*256
            AudioFormat.ENCODING_PCM_24BIT_PACKED->{input.get();input.short.toInt()}
            AudioFormat.ENCODING_PCM_32BIT->input.int shr 16
            else->error(tr(R.string.ui_codificacion_pcm_incompatible))
        }
        while(input.hasRemaining()){val l=sample();val r=if(channels==2)sample() else l;out.write(l);out.write(l shr 8);out.write(r);out.write(r shr 8)}
    }
}
