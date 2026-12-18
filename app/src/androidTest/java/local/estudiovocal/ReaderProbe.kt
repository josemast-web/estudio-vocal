package local.estudiovocal
import android.app.Activity
import android.app.Instrumentation
import android.app.UiAutomation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal fun Instrumentation.checkReader(){
    val out=StringBuilder()
    val vm=(targetContext.applicationContext as VocalApp).studio
    val previous=vm.dir
    var fixture:File?=null
    var opened:Activity?=null
    try{
        val ctx=targetContext;check(ctx.packageName.endsWith(".prueba"))
        val ui=getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val screenReader=ctx.getSystemService(AccessibilityManager::class.java)
        check(screenReader.isTouchExplorationEnabled){"Exploración táctil inactiva"}
        check(screenReader.getEnabledAccessibilityServiceList(-1).any{it.id.contains("talkback",true)}){"TalkBack inactivo"}
        out.appendLine("Servicio TalkBack activo y exploración táctil habilitada")
        val take=Clip(file=uuid()+".wav",track=0,at=RATE.toLong(),offset=0,length=RATE.toLong(),label="Voz de prueba")
        val folder=vm.library.create(Song(name="Verificación de TalkBack",clips=listOf(take)))
        fixture=folder
        val wav=ByteBuffer.allocate(44+2*RATE).order(ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(36+2*RATE).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(1).putInt(RATE).putInt(2*RATE).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(2*RATE)
        File(folder,take.file).writeBytes(wav.array())
        runOnMainSync{vm.activate(folder)}
        val activity=startActivitySync(Intent(ctx,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        opened=activity
        fun find(match:(AccessibilityNodeInfo)->Boolean):AccessibilityNodeInfo{
            fun walk(n:AccessibilityNodeInfo):AccessibilityNodeInfo?{if(match(n))return n
                for(i in 0 until n.childCount){val child=n.getChild(i)?:continue;walk(child)?.let{return it}}
                return null}
            repeat(24){ui.clearCache();ui.rootInActiveWindow?.let{walk(it)}?.let{return it};SystemClock.sleep(180)}
            error("No se encontró un control en la ventana del lector.")
        }
        fun click(text:String){var n=find{it.text?.toString()==text||it.contentDescription?.toString()==text}
            while(!n.isClickable)n=n.parent?:error(text)
            check(n.performAction(AccessibilityNodeInfo.ACTION_CLICK));SystemClock.sleep(400)}
        val startup=find{it.text?.toString() in listOf("Omitir","Ayuda")}
        if(startup.text?.toString()=="Omitir")click("Omitir")
        click("Ayuda");click("Primeros pasos")
        val heading=find{it.isHeading&&it.text?.toString()=="Tu estudio en el teléfono"}
        if(heading.isAccessibilityFocused)heading.performAction(AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS)
        val focused=ui.executeAndWaitForEvent({heading.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)},
            {it.eventType==AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED&&it.packageName?.toString()==ctx.packageName},5000)
        out.appendLine("Encabezado enfocado por accesibilidad: "+focused.text.joinToString(" "))
        click("Siguiente");find{it.isHeading&&it.text?.toString()=="Elige tempo y tonalidad"}
        out.appendLine("Segundo paso expuesto al lector");click("Cerrar")
        val clip=find{it.contentDescription?.toString()?.startsWith("Voz de prueba,")==true}
        check(clip.actionList.any{it.label?.toString()=="Recortar"});check(clip.actionList.any{it.label?.toString()=="Dividir"})
        out.appendLine("Acciones de cada toma disponibles con TalkBack activo")
        finish(Activity.RESULT_OK,Bundle().apply{putString("stream",out.toString()+"LECTOR_OK")})
    }catch(t:Throwable){finish(Activity.RESULT_CANCELED,Bundle().apply{putString("stream",out.toString()+t.stackTraceToString())})}
    finally{
        runOnMainSync{opened?.finish();if(fixture!=null)vm.activate(previous)}
        fixture?.let(vm.library::deleteSession)
    }
}
