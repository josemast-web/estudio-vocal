package local.estudiovocal

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs

internal fun Instrumentation.checkEditor(){
    val report=StringBuilder()
    fun checkLine(name:String,ok:Boolean){check(ok){name};report.appendLine(name)}
    try{
        val ctx=targetContext
        check(ctx.packageName.endsWith(".prueba"))
        val app=ctx.applicationContext as VocalApp
        val vm=app.studio
        fun main(block:()->Unit){var error:Throwable?=null;runOnMainSync{try{block()}catch(t:Throwable){error=t}};error?.let{throw it}}
        main{vm.newSong("Prueba editor 1.2")}
        val clip=Clip(file=uuid()+".wav",track=0,at=24000,offset=12000,length=96000,label="Voz de prueba")
        val file=File(vm.dir,clip.file)
        val source=java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val count=180000
        source.put("RIFF".toByteArray()).putInt(36+count*2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE*2).putShort(2).putShort(16).put("data".toByteArray()).putInt(count*2)
        RandomAccessFile(file,"rw").use{it.write(source.array());it.setLength(44+count*2L)}
        main{
            vm.change(vm.song.copy(bpm=120,clips=listOf(clip)))
            vm.select(0,clip);vm.move(clip,48000,2)
            checkLine("Mover entre voces",vm.clip?.track==2&&vm.clip?.at==48000L)
            vm.trim(vm.clip!!,60000,true);checkLine("Recortar inicio conserva la fuente",vm.clip?.offset==24000L)
            vm.trim(vm.clip!!,156000,false);checkLine("Extender final dentro del original",vm.clip?.length==96000L)
            vm.edit(vm.clip!!.copy(fadeIn=6000,fadeOut=12000))
            vm.duplicate(vm.clip!!);checkLine("Duplicar conserva fundidos y archivo",vm.clip!!.at==156000L&&vm.clip!!.fadeOut==12000L&&vm.song.clips.size==2)
            vm.cursor=vm.clip!!.at+12000;vm.cut(2);vm.cut(3);vm.undo()
            checkLine("Dividir, eliminar y deshacer",vm.song.clips.size==3)
            vm.place(Piano(0,2,2,false,4,4));vm.place(Piano(0,0,0,false,4,4))
            vm.place(Piano(0,1,1,false,4,4))
            checkLine("Insertar una nota entre dos limita ambos extremos",vm.song.notes.sortedBy{it.beat}.map{it.beats}==listOf(1,1,4))
            vm.resizeNote(vm.song.notes.first{it.beat==2},30);checkLine("Límite de 24 y continuación al siguiente compás",vm.song.noteAt(vm.song.frame(3))?.beats==24)
            for(m in listOf(3,4,6)){val s=vm.song.copy(meter=m);check(snapFrame(s.frame(1)-10,s,2)==s.frame(1));check(snapFrame(s.frame(0,1)+10,s,1)==s.frame(0,1))}
            val v=Viewport(0,4.0);val cursor=vm.cursor;v.transform(-.25,2.0,.5,vm.song)
            checkLine("Desplazamiento y zoom conservan cursor",v.start>0&&v.bars==2.0&&vm.cursor==cursor)
            vm.change(vm.song.copy(mix=vm.song.mix.copy(solo=2)));checkLine("Solo se guarda y se recupera",vm.library.load(vm.dir).mix.solo==2)
            vm.change(vm.song.copy(clips=listOf(clip),notes=emptyList(),mix=vm.song.mix.copy(solo=-1)))
            vm.select(0,clip);vm.cursor=clip.at
            checkLine("Cuatro temas y 29 pasos",helpTopics.map{it.steps.size}==listOf(8,7,8,6))
        }
        val launch=Intent(ctx,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val activity=startActivitySync(launch)
        val automation=uiAutomation
        automation.serviceInfo=automation.serviceInfo.apply{eventTypes=android.view.accessibility.AccessibilityEvent.TYPES_ALL_MASK;notificationTimeout=0}
        fun node(match:(AccessibilityNodeInfo)->Boolean):AccessibilityNodeInfo?{
            fun walk(n:AccessibilityNodeInfo):AccessibilityNodeInfo?{
                if(match(n))return n
                for(i in 0 until n.childCount){val c=n.getChild(i)?:continue;walk(c)?.let{return it}}
                return null
            }
            for(i in 0..50){
                uiAutomation.clearCache()
                val root=uiAutomation.rootInActiveWindow
                root?.refresh()
                if(root!=null){
                    val wait=root.findAccessibilityNodeInfosByText("Wait").firstOrNull{it.packageName?.toString()=="android"}
                    if(wait!=null){var button:AccessibilityNodeInfo?=wait;while(button!=null&&!button.isClickable)button=button.parent;button?.performAction(AccessibilityNodeInfo.ACTION_CLICK)}
                    else walk(root)?.let{return it}
                }
                SystemClock.sleep(200)
            }
            return null
        }
        fun action(name:String){val n=node{it.text?.toString()==name||it.contentDescription?.toString()==name}?:error(name)
            var target:AccessibilityNodeInfo?=n;while(target!=null&&!target.isClickable)target=target.parent
            check(target?.performAction(AccessibilityNodeInfo.ACTION_CLICK)==true){name};SystemClock.sleep(350)}
        val first=node{it.text?.toString()=="Omitir"||it.contentDescription?.toString()?.startsWith("Voz de prueba,")==true}?:error("Ventana inicial")
        if(first.text?.toString()=="Omitir")action("Omitir")
        var take=node{it.contentDescription?.toString()?.startsWith("Voz de prueba,")==true}?:error("Nodo individual de toma")
        check(take.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        SystemClock.sleep(300)
        take=node{it.contentDescription?.toString()?.startsWith("Voz de prueba,")==true}!!
        val actions=take.actionList.mapNotNull{it.label?.toString()}
        checkLine("Acciones de accesibilidad por toma",listOf("Recortar","Dividir","Duplicar","Mover un paso adelante").all{it in actions})
        val moveAction=take.actionList.first{it.label?.toString()=="Mover un paso adelante"}
        check(take.performAction(moveAction.id));SystemClock.sleep(400)
        checkLine("Edición invocada por la API de accesibilidad",vm.clip?.at==clip.at+24000)
        fun rect(find:(AccessibilityNodeInfo)->Boolean):Rect {
            val n=node(find)?:error("No se encontró el control para el gesto")
            return Rect().also{n.getBoundsInScreen(it)}
        }
        fun drag(x:Float,y:Float,endX:Float,endY:Float,longPress:Boolean=false){
            val down=SystemClock.uptimeMillis()
            fun inject(kind:Int,atX:Float,atY:Float){
                val e=android.view.MotionEvent.obtain(down,SystemClock.uptimeMillis(),kind,atX,atY,0)
                e.source=android.view.InputDevice.SOURCE_TOUCHSCREEN
                try{check(uiAutomation.injectInputEvent(e,true))}finally{e.recycle()}
            }
            fun pixelBeforeDrag():Int{
                val shot=uiAutomation.takeScreenshot()
                return try{shot.getPixel(x.toInt()+3,y.toInt()-7)}finally{shot.recycle()}
            }
            val before=if(longPress)pixelBeforeDrag() else 0
            inject(0,x,y);SystemClock.sleep(if(longPress)900 else 55)
            if(longPress)checkLine("Respuesta visual con el dedo quieto antes de arrastrar",pixelBeforeDrag()!=before)
            for(i in 1..8){inject(2,x+(endX-x)*i/8,y+(endY-y)*i/8);SystemClock.sleep(25)}
            inject(1,endX,endY);waitForIdleSync();SystemClock.sleep(700)
        }
        fun takeRect()=rect{it.contentDescription?.toString()?.startsWith("Voz de prueba,")==true}
        val lane0=rect{it.contentDescription?.toString()=="Voz 1, línea de tiempo"}
        val lane1=rect{it.contentDescription?.toString()=="Voz 2, línea de tiempo"}
        var box=takeRect()
        val dx=lane0.width()/16f
        val xStart=lane0.left+(vm.clip!!.at+vm.clip!!.length/2).toFloat()/vm.song.frame(4)*lane0.width()
        drag(xStart,lane0.exactCenterY(),xStart+dx,lane1.exactCenterY(),true)
        checkLine("Arrastre largo cambia de carril con imán",vm.clip?.track==1&&vm.clip!!.at%24000L==0L)
        val transport=rect{it.text?.toString()=="Reproducir"}
        for(label in listOf("Editar","Dividir","Eliminar","Volumen","Preparar grabación")){
            val bounds=rect{it.text?.toString()==label}
            check(bounds.width()>0&&bounds.height()>0&&bounds.bottom<=transport.top){label}
        }
        checkLine("Barra contextual visible sobre el transporte",true)
        action("Dividir")
        checkLine("Dividir explica el punto de corte fuera de la toma",
            node{it.text?.toString()=="Coloca el cursor dentro de la toma."}!=null)
        val lastLane=rect{it.contentDescription?.toString()=="Click, línea de tiempo"}
        val actionsTop=rect{it.text?.toString()=="Editar"}.top
        checkLine("Los ocho carriles caben a 720 × 1440 con una toma seleccionada",
            lastLane.height()>=lane0.height()-2 && lastLane.top>lane1.bottom && lastLane.bottom<=actionsTop)
        val nav=rect{it.contentDescription?.toString()=="Página siguiente"}
        val rule=rect{it.text?.toString()=="Compás"}
        val fade=rect{it.contentDescription?.toString()=="Tiradores · Fundido"}
        val snap=rect{it.text?.toString()=="Imán · Pulso"}
        val zoom=rect{it.text?.toString()=="Zoom"}
        val density=ctx.resources.displayMetrics.density
        checkLine("Navegación, zoom, imán y tiradores en una fila; regla en la segunda",
            listOf(fade,snap,zoom).all{it.centerY() in nav.top..nav.bottom&&it.width()>0&&it.right<=lane0.right} &&
                rule.top>=nav.bottom-2 && rule.bottom<=lane0.top)
        checkLine("Gutter de 60 dp con letra normal",kotlin.math.abs(lane0.left/density-60)<1)
        val screen=uiAutomation.takeScreenshot()
        try{File(ctx.cacheDir,"ocho-carriles-1.5.png").outputStream().use{screen.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}}finally{screen.recycle()}
        action("Más");action("Solo")
        checkLine("Solo está en Más y se aplica al carril elegido",vm.song.mix.solo==vm.track)
        action("Más");action("Quitar solo")
        val orphan=File(vm.dir,uuid()+".wav").apply{writeBytes(ByteArray(512))}
        action("Sesiones");action("Liberar espacio")
        checkLine("Vista previa desde Sesiones conserva el archivo",node{it.text?.toString()?.startsWith("Archivos sin uso: 1")==true}!=null&&orphan.exists())
        action("Borrar archivos sin uso")
        checkLine("Confirmación de limpieza y resultado en pantalla",node{it.text?.toString()?.contains("No hay archivos sin uso")==true}!=null&&!orphan.exists()&&file.isFile)
        action("Cerrar");waitForIdleSync()
        val oldLength=vm.clip!!.length
        val leftHandle=takeRect()
        uiAutomation.waitForIdle(300,5000)
        val left=leftHandle.left+8f
        drag(left,leftHandle.exactCenterY(),left+dx,leftHandle.exactCenterY())
        checkLine("Recorte desde el borde",vm.clip!!.length<oldLength)
        action("Tiradores · Fundido");waitForIdleSync()
        val handle=takeRect()
        val right=handle.right-8f
        drag(right,handle.exactCenterY(),right-dx,handle.exactCenterY())
        checkLine("Fundido desde el tirador",vm.clip!!.fadeOut>0)
        action("Tiradores · Recorte");waitForIdleSync()
        val previous=vm.cursor;action("Página siguiente");checkLine("Página siguiente conserva cursor",vm.cursor==previous)
        action("Página anterior")
        fun pinch(){
            val lane=rect{it.contentDescription?.toString()=="Voz 2, línea de tiempo"}
            val center=lane.exactCenterX();val y=lane.exactCenterY();val down=SystemClock.uptimeMillis()
            fun send(kind:Int,dist:Float,count:Int){
                val properties=Array(count){i->android.view.MotionEvent.PointerProperties().apply{id=i;toolType=android.view.MotionEvent.TOOL_TYPE_FINGER}}
                val coords=Array(count){i->android.view.MotionEvent.PointerCoords().apply{x=center+if(i==0)-dist else dist;this.y=y;pressure=1f;size=1f}}
                val event=android.view.MotionEvent.obtain(down,SystemClock.uptimeMillis(),kind,count,properties,coords,0,0,1f,1f,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0)
                try{check(uiAutomation.injectInputEvent(event,true))}finally{event.recycle()}
            }
            val distance=lane.width()*.13f
            send(0,distance,1);send(5 or (1 shl 8),distance,2)
            for(i in 1..8){send(2,distance*(1+i*.12f),2);SystemClock.sleep(25)}
            send(6 or (1 shl 8),distance*1.96f,2);send(1,distance*1.96f,1);SystemClock.sleep(400)
        }
        fun handleWidth():Int{
            val image=uiAutomation.takeScreenshot()
            try{
                val row=lane1.bottom-9
                val columns=(lane1.left until lane1.right).filter{(image.getPixel(it,row) and 0xffffff)==0x91d7dc}
                check(columns.size>=2){"No se encontraron los dos tiradores de la toma."}
                return columns.last()-columns.first()
            }finally{image.recycle()}
        }
        val beforePinch=handleWidth();val cursorBeforePinch=vm.cursor
        // Zoom around the content, then return the viewport to its first page.
        pinch();action("Página anterior")
        checkLine("Pellizco real aumenta el ancho y conserva el cursor",handleWidth()>beforePinch*1.4&&vm.cursor==cursorBeforePinch)
        action("Ayuda");checkLine("Ayuda desde cabecera",node{it.text?.toString()=="Primeros pasos"}!=null);action("Cerrar")
        main{vm.testLevel()};SystemClock.sleep(1000);main{check(vm.testingLevel);vm.stopLevel()}
        checkLine("Prueba de nivel sin crear toma",vm.song.clips.size==1)
        main{vm.setPreparation(true,2);vm.cursor=RATE*3L;vm.start(true)}
        var deadline=SystemClock.elapsedRealtime()+15000
        while(!vm.recording&&SystemClock.elapsedRealtime()<deadline)SystemClock.sleep(80)
        check(vm.recording);checkLine("Cuenta previa y preescucha en marcha",vm.leadRemaining>0L)
        while((vm.leadRemaining>0||vm.elapsed<RATE)&&SystemClock.elapsedRealtime()<deadline)SystemClock.sleep(100)
        main{vm.stop()}
        val captured=vm.song.clips.last()
        checkLine("La toma excluye la cuenta y conserva el punto de entrada",vm.song.clips.size==2&&abs(captured.at-RATE*3L)<RATE&&captured.length in RATE/2L..RATE*3L)
        main{vm.setPreparation(false,0);activity.finish()}
        finish(Activity.RESULT_OK,Bundle().apply{putString("stream",report.toString()+"EDITOR_OK")})
    }catch(t:Throwable){
        runCatching{val screen=uiAutomation.takeScreenshot();File(targetContext.cacheDir,"editor-fallo.png").outputStream().use{screen.compress(android.graphics.Bitmap.CompressFormat.PNG,90,it)};screen.recycle()
            val vm=(targetContext.applicationContext as VocalApp).studio;report.appendLine("Selección: "+vm.selected+" pista "+vm.track+" toma "+vm.clip+" cursor "+vm.cursor)
            fun dump(n:AccessibilityNodeInfo){val bounds=Rect();n.getBoundsInScreen(bounds)
                if(!n.text.isNullOrEmpty()||!n.contentDescription.isNullOrEmpty())report.appendLine(n.text.toString()+" / "+n.contentDescription+" "+bounds)
                for(i in 0 until n.childCount)n.getChild(i)?.let{dump(it)}}
            uiAutomation.rootInActiveWindow?.let{dump(it)}
        }
        finish(Activity.RESULT_CANCELED,Bundle().apply{putString("stream",report.toString()+t.stackTraceToString())})}
}
