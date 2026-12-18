package local.estudiovocal

internal enum class ExportFormat(val code:String,val mime:String,val extension:String){
    MP3("mp3","audio/mpeg","mp3"),
    WAV("wav","audio/wav","wav"),
    PROJECT("proyecto","application/zip","vocal.zip")
}

// Click is a monitor only. Solo affects playback, not the saved mix.
internal val exportTracks=listOf(0,1,2,3,4,5,7)
internal fun Song.hasPart(t:Int)=when(t){
    5->notes.isNotEmpty()
    7->base!=null
    else->clips.any{it.track==t}
}
private fun Song.audible(t:Int)=when(t){
    5->meter!=0 && notes.isNotEmpty() && !muted[5] && volumes[5]>0
    7->base!=null && !mix.baseMute && mix.baseVolume>0
    else->!muted[t] && volumes[t]>0 && clips.any{it.track==t && it.gain>0}
}

internal data class ExportSpec(val format:ExportFormat,val stem:Int=-1,val options:ExportOptions=ExportOptions()){
    val project get()=format==ExportFormat.PROJECT
    val outputTrack get()=if(project)-1 else stem

    fun fileName(song:Song):String{
        val name=song.name.replace(Regex("[^\\p{L}\\p{N} _-]"),"_")
        val track=if(outputTrack>=0)" - "+trackName(outputTrack) else ""
        return name+track+"."+format.extension
    }

    fun duration(song:Song)=song.duration(outputTrack,export=!project)

    fun tracks(song:Song)=exportTracks.filter{t->
        when{
            project->song.hasPart(t)
            stem>=0->stem==t && song.audible(t)
            else->(t!=7 || song.mix.baseExport) && song.audible(t)
        }
    }

    fun problem(song:Song):Int?=when{
        project->null
        song.mix.master==0->R.string.export_master_off
        tracks(song).isNotEmpty() && duration(song)>0->null
        stem==5 && song.meter==0->R.string.export_meter_off
        stem>=0->R.string.export_muted
        song.base!=null && !song.mix.baseExport->R.string.export_base_off
        song.notes.isNotEmpty() && song.meter==0->R.string.export_meter_off
        exportTracks.any{song.hasPart(it)}->R.string.export_muted
        else->R.string.export_no_audio
    }

    fun bytes(frames:Long):Long?=when(format){
        ExportFormat.WAV->44L+frames*2*options.channels
        ExportFormat.MP3->frames*options.bitrate*1000/(8L*RATE)
        ExportFormat.PROJECT->null
    }
}

internal fun sizeLabel(bytes:Long)=when{
    bytes>=1_000_000_000L->"%.1f GB".format(bytes/1e9)
    bytes>=1_000_000L->"%.1f MB".format(bytes/1e6)
    else->maxOf(1L,(bytes+500)/1000).toString()+" kB"
}
