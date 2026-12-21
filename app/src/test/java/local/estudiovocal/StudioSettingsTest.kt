package local.estudiovocal

import org.junit.Assert.*
import org.junit.Test

class StudioSettingsTest {
    private val song=Song(name="Test")
    private val clip=Clip(file=uuid()+".wav",track=4,at=0,offset=0,length=RATE.toLong(),label="Test")

    @Test fun optionalLanesSurviveSaveAndAppearForExistingAudio(){
        assertEquals(listOf(0,1,2,3,6),song.lanes)
        val expanded=song.copy(pianoLane=true,fifthVoice=true)
        assertEquals(listOf(0,1,2,3,4,5,6),Song.read(expanded.json()).lanes)
        val legacy=song.copy(clips=listOf(clip),notes=listOf(Piano(0,0,0,true,4,2)),
            base=BaseTrack(uuid()+".wav",RATE.toLong(),"Base")).json()
        legacy.remove("pianoLane")
        legacy.remove("fifthVoice")
        legacy.remove("mix")
        assertEquals(listOf(0,1,2,3,4,5,7,6),Song.read(legacy.toString()).lanes)
    }

    @Test fun linkedFadersFollowLeadAndPreserveManualLevels(){
        val s=song.copy(volumes=listOf(1500,320,400,600,700,900))
        for(t in 1..4)assertEquals(1200,s.volume(t))
        assertEquals(900,s.volume(5))
        assertEquals(1000,s.volume(7))
        val reduced=s.copy(mix=s.mix.copy(voiceReduction=35))
        assertEquals(975,Song.read(reduced.json().toString()).volume(4))
        val independent=reduced.copy(mix=reduced.mix.copy(linkedVoices=false))
        assertEquals(independent,Song.read(independent.json().toString()))
        for(t in 0..5)assertEquals(s.volumes[t],independent.volume(t))
    }

    @Test fun silentBackingIsSkippedByGuideAndExport(){
        val s=song.copy(click=false,clips=listOf(clip),mix=MixSettings(voiceReduction=100))
        assertFalse(s.hasGuide(false))
        assertTrue(s.hasGuide(true))
        assertTrue(ExportSpec(ExportFormat.WAV).tracks(s).isEmpty())
        val independent=s.copy(mix=s.mix.copy(linkedVoices=false))
        assertTrue(independent.hasGuide(false))
        assertEquals(listOf(4),ExportSpec(ExportFormat.WAV).tracks(independent))
    }

    @Test fun oneBarEndsAtPunchAndDoesNotRepeatDuringLongPreRoll(){
        for((meter,frames) in listOf(3 to 72000L,4 to 96000L,6 to 48000L)){
            val s=song.copy(meter=meter,bpm=120)
            assertEquals(frames,s.countFrames(true))
            assertEquals(0L,s.countFrames(false))
            assertEquals(0,s.countPulse(frames+1))
            for(i in 0 until meter)assertEquals(i+1,s.countPulse(frames-s.frame(0,i)))
            assertEquals(meter,s.countPulse(1))
            assertEquals(0,s.countPulse(0))
        }
        assertEquals(0L,song.copy(meter=0).countFrames(true))
    }

    @Test fun originalGainAndSourceAreBackedUp(){
        val processed=clip.copy(dryFile=uuid()+".wav",dryGain=1350,gain=730,dryOffset=45)
        val s=song.copy(clips=listOf(processed))
        assertEquals(s,Song.read(s.json().toString()))
        assertEquals(setOf(processed.file,processed.dryFile),s.audioFiles())
        val legacy=song.copy(clips=listOf(clip)).json()
        legacy.getJSONArray("clips").getJSONArray(0).remove(13)
        assertNull(Song.read(legacy).clips.single().dryGain)
    }
}
