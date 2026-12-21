package local.estudiovocal

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.util.UUID
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import java.security.MessageDigest
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.*

const val RATE = 48000
fun uuid() = UUID.randomUUID().toString()
fun timeLabel(frames: Long): String {
    val ms = frames.coerceAtLeast(0) / 48
    return "%d:%02d.%02d".format(java.util.Locale.ROOT, ms/60000, ms/1000%60, ms/10%100)
}
data class Clip(val id:String=uuid(), val file:String, val track:Int, val at:Long, val offset:Long, val length:Long,
                val gain:Int=1000, val fadeIn:Long=0, val fadeOut:Long=0, val label:String=tr(R.string.ui_toma), val dryFile:String="", val dryOffset:Long=0,val passes:Passes?=null,val dryGain:Int?=null) {
    fun json()=JSONArray(listOf(id,file,track,at,offset,length,gain,fadeIn,fadeOut,label,dryFile,dryOffset,passes?.json(),dryGain))
}
data class Piano(val bar:Int,val beat:Int,val degree:Int,val chord:Boolean,val octave:Int,val beats:Int){
    fun json()=JSONArray(listOf(bar,beat,degree,chord,octave,beats))
}
data class Song(val name:String=tr(R.string.ui_sesion_vocal),val bpm:Int=96,val meter:Int=4,val click:Boolean=true,val root:Int=0,
    val minor:Boolean=false,val clips:List<Clip> = emptyList(),val notes:List<Piano> = emptyList(),
    val volumes:List<Int> = List(6){1000},val muted:List<Boolean> = List(6){false},val latency:Int=0,val base:BaseTrack?=null,val mix:MixSettings=MixSettings(),val loop:LoopRegion=LoopRegion(),
    val fifthVoice:Boolean=false,val pianoLane:Boolean=false){
    val lanes get()=buildList {
        addAll(0..3)
        if(fifthVoice || mix.solo==4 || clips.any{it.track==4})add(4)
        if(pianoLane || mix.solo==5 || notes.isNotEmpty())add(5)
        if(base!=null)add(7)
        add(6)
    }
    fun linked(t:Int)=mix.linkedVoices && t in 1..4
    fun volume(t:Int)=when {
        linked(t)->(volumes[0]*(100-mix.voiceReduction)+50)/100
        t==7->mix.baseVolume
        else->volumes.getOrElse(t){1000}
    }
    fun countFrames(enabled:Boolean)=if(enabled && meter!=0)frame(1) else 0L
    fun countPulse(remaining:Long):Int {
        if(meter==0 || remaining !in 1L..frame(1))return 0
        return (1..beats).last{frame(0,it-1)<=frame(1)-remaining}
    }
    val scale get()=if(minor) listOf(0,2,3,5,7,8,10) else listOf(0,2,4,5,7,9,11)
    val beats get()=if(meter==3)3 else if(meter==6)6 else 4
    val beatFrames get()=RATE*60.0/bpm/(if(meter==6)3 else 1)
    fun frame(bar:Int,beat:Int=0)=((bar.toLong()*beats+beat)*beatFrames).roundToLong()
    fun midi(degree:Int,octave:Int)=(octave+1+degree/7)*12+root+scale[degree%7]
    fun pitches(n:Piano)=(if(n.chord)listOf(0,2,4) else listOf(0)).map{midi(n.degree+it,n.octave)}
    fun duration(stem:Int=-1,export:Boolean=false):Long{
        val voices=clips.filter{stem==-1||it.track==stem}.maxOfOrNull{it.at+it.length+if(mix.send[it.track]>0)RATE.toLong() else 0}?:0L
        val keys=if(meter==0||stem !in listOf(-1,5))0L else notes.maxOfOrNull{frame(it.bar,it.beat+it.beats)+7200}?:0L
        val backing=if(stem==7||(stem==-1&&(!export||mix.baseExport)))base?.frames?:0 else 0
        return maxOf(voices,keys,backing)
    }
    val end get()=duration()
    fun audioFiles():Set<String> = buildSet{
        base?.let{add(it.file)}
        for(c in clips){add(c.file);if(c.dryFile.isNotEmpty())add(c.dryFile);c.passes?.let{add(it.file)}}
    }
    fun json()=JSONObject().put("version",3).put("fifthVoice",fifthVoice).put("pianoLane",pianoLane).put("loop",loop.json()).put("mix",mix.json()).put("base",base?.json()).put("name",name).put("bpm",bpm).put("meter",meter).put("click",click)
        .put("root",root).put("minor",minor).put("latency",latency).put("clips",JSONArray(clips.map{it.json()}))
        .put("notes",JSONArray(notes.map{it.json()})).put("volumes",JSONArray(volumes)).put("muted",JSONArray(muted))
    fun chordData():LongArray=if(meter==0)longArrayOf() else notes.filter{it.chord}.sortedWith(compareBy<Piano>{it.bar}.thenBy{it.beat}).flatMap{
        listOf(frame(it.bar,it.beat),frame(it.bar,it.beat+it.beats),pitches(it).fold(0){a,n->a or (1 shl (n%12))}.toLong())
    }.toLongArray()
    companion object{
        fun read(json:String):Song=read(JSONObject(json))
        fun read(o:JSONObject):Song{
            require(o.getInt("version") in 1..3)
            val c=o.getJSONArray("clips");val n=o.getJSONArray("notes");require(c.length()<=4096&&n.length()<=8192)
            val clips=(0 until c.length()).map{index->val a=c.getJSONArray(index)
                Clip(a.getString(0),a.getString(1),a.getInt(2),a.getLong(3),a.getLong(4),a.getLong(5),a.getInt(6),a.getLong(7),a.getLong(8),a.getString(9),a.optString(10,""),a.optLong(11,0),Passes.read(a.optJSONArray(12)),if(a.isNull(13))null else a.getInt(13).coerceIn(0,32000)).also{
                    require((it.dryFile.isEmpty()||it.dryFile.matches(Regex("[0-9a-f-]{36}\\.wav")))&&it.dryOffset in 0..1_500_000_000L)
                    require(it.file.matches(Regex("[0-9a-f-]{36}\\.wav"))&&it.track in 0..4&&it.at in 0..1_500_000_000L&&it.offset in 0..1_500_000_000L&&it.length in 1..1_500_000_000L&&it.at+it.length<=2_000_000_000L&&it.gain in 0..32000&&it.fadeIn>=0&&it.fadeOut>=0)
                }}
            val notes=(0 until n.length()).map{val a=n.getJSONArray(it); Piano(a.getInt(0),a.getInt(1),a.getInt(2),a.getBoolean(3),a.getInt(4),a.getInt(5)).also{
                require(it.bar in 0..999&&it.beat in 0..5&&it.degree in 0..6&&it.octave in 2..6&&it.beats in 1..24)
            }}
            return Song(o.getString("name").take(100),o.getInt("bpm"),o.getInt("meter"),o.getBoolean("click"),o.getInt("root"),o.getBoolean("minor"),clips,notes,
                List(6){o.getJSONArray("volumes").getInt(it).coerceIn(0,2000)},List(6){o.getJSONArray("muted").getBoolean(it)},o.optInt("latency").coerceIn(-500,500),o.optJSONObject("base")?.let(BaseTrack::read),MixSettings.read(o.optJSONObject("mix")),LoopRegion.read(o.optJSONArray("loop")),
                o.optBoolean("fifthVoice"),o.optBoolean("pianoLane")).also{
                    require(it.bpm in 30..300&&it.meter in listOf(0,3,4,6)&&it.root in 0..11)
            }
        }
    }
}
object Native{
    init{System.loadLibrary("vocal")}
    external fun prepare(paths:Array<String>,clips:LongArray,notes:LongArray,sampleDir:String,bpm:Int,meter:Int,click:Boolean,piano:Int,settings:LongArray,master:Int,calibration:Int)
    external fun start(at:Long,path:String)
    external fun startTake(at:Long,path:String,lead:Long,count:Long,loopA:Long=0,loopB:Long=0,guidePercent:Int=100,expectedOutput:Int=0)
    external fun checkGuide(input:String,output:String,frames:Long,at:Long,lead:Long,count:Long,loopA:Long,loopB:Long,percent:Int,correction:Long):Int
    external fun status(what:Int):Long
    external fun stop():Long
    external fun exportMix(path:String,length:Long,mp3:Boolean,channels:Int=2,bitrate:Int=256,streaming:Boolean=false,trim:Double=1.0)
    external fun resample(from:String,to:String,hz:Int):Long
    external fun segmentLufs(at:Long,count:Long):Double
    external fun filePeak(path:String):Double
    external fun autoVoice(source:String,out:String,offset:Long,length:Long):Int
    external fun effect(source:String,out:String,offset:Long,length:Long,mode:Int,key:Int,minor:Boolean,steps:Int,strength:Float,at:Long,chords:LongArray)
}
private const val archiveEntryLimit=16_384
private const val archiveManifestLimit=8_000_000
private const val archiveBytesLimit=4_000_000_000L

private fun archiveStates(manifest:ByteArray):List<Song>{
    val json=JSONObject(manifest.toString(Charsets.UTF_8))
    return buildList{
        add(Song.read(json))
        for(key in listOf("undo","redo"))if(json.has(key)){
            val states=json.getJSONArray(key)
            require(states.length()<=48)
            for(i in 0 until states.length())add(Song.read(states.getJSONObject(i)))
        }
    }
}

private fun checkArchiveAudio(directory:File,states:List<Song>){
    val lengths=mutableMapOf<Pair<String,Int>,Long>()
    fun frames(name:String,channels:Int=1):Long=lengths.getOrPut(name to channels){checkWave(File(directory,name),channels)}
    for(song in states){
        song.base?.let{require(frames(it.file,2)==it.frames)}
        for(clip in song.clips){
            require(frames(clip.file)>=clip.offset+clip.length)
            clip.passes?.let{require(frames(it.file)==it.total)}
            if(clip.dryFile.isNotEmpty())require(frames(clip.dryFile)>=clip.dryOffset+clip.length)
        }
    }
}

internal class SessionArchive(
    private val directory:File, private val manifest:ByteArray, val name:String, private val audio:Set<String>
){
    val revision:String=MessageDigest.getInstance("SHA-256").digest(manifest).joinToString(""){"%02x".format(it)}
    fun write(dest:OutputStream,checkCancelled:()->Unit){
        ZipOutputStream(dest.buffered()).use{zip->
            zip.setLevel(java.util.zip.Deflater.BEST_SPEED)
            zip.putNextEntry(ZipEntry("sesion.json"))
            zip.write(manifest)
            zip.closeEntry()
            val buffer=ByteArray(64*1024)
            for(file in audio){
                checkCancelled()
                zip.putNextEntry(ZipEntry(file))
                File(directory,file).inputStream().use{input->
                    while(true){
                        checkCancelled()
                        val count=input.read(buffer)
                        if(count<0)break
                        zip.write(buffer,0,count)
                    }
                }
                zip.closeEntry()
            }
        }
    }
}

class Library(val context:Context){
    private val audioFilesLock=ReentrantLock()
    internal fun <T> keepAudioFiles(action:()->T):T=audioFilesLock.withLock(action)
    val root=File(context.noBackupFilesDir,"sesiones").apply{mkdirs()}
    val piano=File(context.noBackupFilesDir,"teclas").apply{mkdirs()}
    init{ for(note in context.assets.list("teclas").orEmpty()){
        val dest=File(piano,note)
        context.assets.open("teclas/$note").use{input->if(dest.length()!=input.available().toLong())dest.outputStream().use{input.copyTo(it)}}
    }}
    @Synchronized fun save(dir:File,s:Song){atomic(File(dir,"sesion.json"),s.json().toString())}
    fun savedState(dir:File):Triple<Song,List<Song>,List<Song>> {
        val raw=JSONObject(String(AtomicFile(File(dir,"sesion.json")).readFully(),Charsets.UTF_8))
        fun states(key:String):List<Song> {
            val items=raw.optJSONArray(key)?:return emptyList()
            return (max(0,items.length()-48) until items.length()).mapNotNull { i->
                runCatching{Song.read(items.getJSONObject(i))}.getOrNull()
            }
        }
        return Triple(Song.read(raw),states("undo"),states("redo"))
    }
    private var revisionText=java.util.IdentityHashMap<Song,String>()
    @Synchronized fun saveState(dir:File,s:Song,undo:List<Song>,redo:List<Song>):Pair<List<Song>,List<Song>> {
        val cache=java.util.IdentityHashMap<Song,String>()
        fun recent(states:List<Song>):List<Song>{
            var size=0
            val keep=ArrayDeque<Song>()
            for(state in states.asReversed().take(48)){
                val json=revisionText[state]?:state.json().toString()
                size+=json.length
                if(keep.isNotEmpty()&&size>1_000_000)break
                cache[state]=json;keep.addFirst(state)
            }
            return keep.toList()
        }
        val past=recent(undo);val next=recent(redo)
        // Each cached string is one complete, internally serialized JSON object.
        val current=revisionText[s]?:s.json().toString()
        val manifest=buildString{
            append(current,0,current.length-1)
            append(",\"undo\":");past.joinTo(this,prefix="[",postfix="]"){cache.getValue(it)}
            append(",\"redo\":");next.joinTo(this,prefix="[",postfix="]"){cache.getValue(it)}
            append('}')
        }
        atomic(File(dir,"sesion.json"),manifest)
        cache[s]=current;revisionText=cache
        return past to next
    }
    fun load(dir:File)=Song.read(String(AtomicFile(File(dir,"sesion.json")).readFully(),Charsets.UTF_8))
    internal fun sessionFolders():List<File> = root.listFiles().orEmpty().filter { folder ->
        !folder.name.startsWith("import-") && !folder.name.startsWith("deleted-") &&
            Files.isDirectory(folder.toPath(), NOFOLLOW_LINKS) &&
            (File(folder,"sesion.json").isFile || File(folder,"sesion.json.bak").isFile)
    }.sortedByDescending{File(it,"sesion.json").lastModified()}

    internal fun deleteSession(folder:File):Boolean=keepAudioFiles{
        val removed=synchronized(this){
            require(folder.parentFile==root && folder.canonicalFile.parentFile==root.canonicalFile &&
                folder in sessionFolders())
            synchronized(WavePeaks){
                File(root,"deleted-"+uuid()).also{check(folder.renameTo(it))}
            }
        }
        removed.deleteRecursively()
    }

    internal fun purgeDeletedSessions()=keepAudioFiles{
        root.listFiles().orEmpty().filter {
            it.name.startsWith("deleted-") && Files.isDirectory(it.toPath(), NOFOLLOW_LINKS)
        }.forEach { it.deleteRecursively() }
    }
    fun create(song:Song):File=File(root,uuid()).apply{check(mkdir());save(this,song)}
    fun atomic(dest:File,data:String){val a=AtomicFile(dest);val f=a.startWrite();try{f.write(data.toByteArray());a.finishWrite(f)}catch(t:Throwable){a.failWrite(f);throw t}}
    fun prepare(dir:File,s:Song,includeClick:Boolean,only:Int=-1,export:Boolean=false,calibration:Int=0){
        val clips=s.clips.filter{!s.muted[it.track]&&(only==-1||only==it.track)}
        val events=if(s.meter==0||s.muted[5]||only !in listOf(-1,5)) emptyList() else s.notes
        val paths=clips.map{File(dir,it.file).path}.toMutableList()
        val config=clips.flatMap{listOf(it.at,it.offset,it.length,it.fadeIn,it.fadeOut,it.gain.toLong(),s.volume(it.track).toLong(),it.track.toLong())}.toMutableList()
        s.base?.takeIf{!s.mix.baseMute&&(only==7||(only==-1&&(!export||s.mix.baseExport)))}?.let{
            paths.add(File(dir,it.file).path);config.addAll(listOf(0L,0L,it.frames,0L,0L,1000L,s.mix.baseVolume.toLong(),7L))}
        Native.prepare(paths.toTypedArray(),config.toLongArray(),
            events.flatMap{n->s.pitches(n).flatMap{listOf(s.frame(n.bar,n.beat),(n.beats*s.beatFrames).roundToLong(),it.toLong())}}.toLongArray(),
            piano.path,s.bpm,s.meter,includeClick,s.volumes[5],s.mix.packed(),s.mix.master,calibration)
    }
    fun backup(dir:File,s:Song,dest:OutputStream){
        ZipOutputStream(dest.buffered()).use{z->
            z.putNextEntry(ZipEntry("sesion.json"));z.write(s.json().toString().toByteArray());z.closeEntry()
            for(name in s.audioFiles()){z.putNextEntry(ZipEntry(name));File(dir,name).inputStream().use{it.copyTo(z)};z.closeEntry()}
        }
    }
    internal fun <T> withArchive(dir:File,write:(SessionArchive)->T):T=keepAudioFiles{
        val manifest=synchronized(this){
            require(dir in sessionFolders())
            AtomicFile(File(dir,"sesion.json")).readFully()
        }
        require(manifest.size<archiveManifestLimit)
        val states=archiveStates(manifest)
        val audio=states.flatMapTo(mutableSetOf()){it.audioFiles()}
        require(audio.size<archiveEntryLimit)
        // Edits may commit a new manifest. Only cleanup and deletion share this file lock.
        var bytes=manifest.size.toLong()
        for(name in audio){
            val source=File(dir,name)
            require(Files.isRegularFile(source.toPath(),NOFOLLOW_LINKS))
            bytes+=source.length()
            require(bytes<archiveBytesLimit)
        }
        checkArchiveAudio(dir,states)
        write(SessionArchive(dir,manifest,states.first().name,audio))
    }
    fun restore(input:InputStream):File{
        val tmp=File(root,"import-"+uuid());check(tmp.mkdir())
        try{
            val seen=mutableSetOf<String>();var total=0L
            ZipInputStream(input.buffered()).use{z->while(true){
                val e=z.nextEntry?:break;val name=e.name
                require((name=="sesion.json"||name.matches(Regex("[0-9a-f-]{36}\\.wav")))&&seen.add(name)&&seen.size<=archiveEntryLimit)
                val f=File(tmp,name);f.outputStream().use{out->val buf=ByteArray(32768);var size=0L
                    while(true){val read=z.read(buf);if(read<=0)break;size+=read;total+=read
                        require(total<archiveBytesLimit&&(name!="sesion.json"||size<archiveManifestLimit));out.write(buf,0,read)}}
            }}
            checkArchiveAudio(tmp,archiveStates(File(tmp,"sesion.json").readBytes()))
            val dest=File(root,uuid());check(tmp.renameTo(dest));return dest
        }catch(t:Throwable){tmp.deleteRecursively();throw t}
    }
}
fun checkWave(file:File,channels:Int=1):Long{
    RandomAccessFile(file,"r").use{f->val h=ByteArray(44);f.readFully(h);val b=ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN)
        require(String(h,0,4,Charsets.US_ASCII)=="RIFF"&&String(h,8,8,Charsets.US_ASCII)=="WAVEfmt "&&String(h,36,4,Charsets.US_ASCII)=="data"&&b.getShort(20).toInt()==1&&b.getShort(22).toInt()==channels&&b.getInt(24)==RATE&&b.getShort(34).toInt()==16)
        return (f.length()-44)/(2*channels)
    }
}
fun repairWave(file:File):Long{
    if(file.length()<=44)return 0
    val frames=checkWave(file)
    RandomAccessFile(file,"rw").use{f->f.setLength(44+2*frames);f.seek(4);f.writeInt(Integer.reverseBytes((36+2*frames).toInt()));f.seek(40);f.writeInt(Integer.reverseBytes((2*frames).toInt()))}
    return frames
}
fun peak(file:File,c:Clip):Int {
    var maxValue=0;val buf=ByteArray(16384)
    RandomAccessFile(file,"r").use{f->f.seek(44+2*c.offset);var left=c.length
        while(left>0){val n=min(left,buf.size/2L).toInt();f.readFully(buf,0,n*2);val b=ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
            repeat(n){maxValue=max(maxValue,abs(b.short.toInt()))};left-=n}}
    return maxValue
}
