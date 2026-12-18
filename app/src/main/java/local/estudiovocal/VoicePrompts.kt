package local.estudiovocal

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED
import android.view.accessibility.AccessibilityManager

internal class VoicePrompts(private val context:Context,private val unavailable:()->Unit){
    private var engine:TextToSpeech?=null
    private var generation=0
    private var ready=false
    fun enable(enabled:Boolean){
        generation++;val token=generation
        ready=false;engine?.shutdown();engine=null
        if(!enabled)return
        engine=TextToSpeech(context){status->
            Handler(Looper.getMainLooper()).post{
                if(generation!=token)return@post
                val tts=engine?:return@post
                val voice=if(status==TextToSpeech.SUCCESS)tts.voices.orEmpty()
                    .filter{it.locale.language=="es"&&!it.isNetworkConnectionRequired&&KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()}
                    .maxByOrNull{it.quality} else null
                ready=voice!=null&&tts.setVoice(voice)==TextToSpeech.SUCCESS
                if(!ready)unavailable()
            }
        }
    }
    fun speak(text:String){
        val reader=context.getSystemService(AccessibilityManager::class.java)
        if(ready&&reader?.isTouchExplorationEnabled!=true)engine?.speak(text,TextToSpeech.QUEUE_FLUSH,null,"capture")
    }
}
