package local.estudiovocal

// Choose the common key spelling for each pitch class. A degree keeps its own
// letter in the scale, e.g. the fourth of F is Bb and the seventh of F# is E#.
private val majorRoots=listOf("C","Db","D","Eb","E","F","F#","G","Ab","A","Bb","B")
private val minorRoots=listOf("C","C#","D","Eb","E","F","F#","G","G#","A","Bb","B")
private const val letters="CDEFGAB"
private val naturalPitch=intArrayOf(0,2,4,5,7,9,11)

internal val Song.rootNames get()=if(minor)minorRoots else majorRoots
internal val Song.keySymbol get()=rootNames[root]+if(minor)"m" else ""

internal fun Song.noteName(degree:Int):String{
    val index=(letters.indexOf(rootNames[root].first())+degree)%7
    val accidental=when((root+scale[degree%7]-naturalPitch[index]+12)%12){
        1->"#"
        11->"b"
        else->""
    }
    return letters[index]+accidental
}

internal fun Song.chordName(degree:Int):String{
    val pitch=midi(degree,4)
    val suffix=when{
        midi(degree+4,4)-pitch==6->"dim"
        midi(degree+2,4)-pitch==3->"m"
        else->""
    }
    return noteName(degree)+suffix
}

internal val harmonySteps=listOf(2,-2,4,-7)
internal fun Song.freeVoiceTracks(clip:Clip)=(0..4).filter{track->
    track!=clip.track && clips.none{it.track==track && it.at<clip.at+clip.length && it.at+it.length>clip.at}
}
