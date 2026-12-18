package local.estudiovocal

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.*

internal const val lastFrame=1_500_000_000L
internal fun snapFrame(frame:Long,s:Song,grid:Int):Long{
    if(grid==0||s.meter==0)return frame.coerceIn(0,lastFrame)
    val step=s.beatFrames*if(grid==2)s.beats else 1
    return ((frame/step).roundToLong()*step).roundToLong().coerceIn(0,lastFrame)
}
internal fun Song.noteAt(position:Long)=notes.lastOrNull{position>=frame(it.bar,it.beat)&&position<frame(it.bar,it.beat+it.beats)}
internal class Viewport(start:Long,bars:Double){
    var start by mutableLongStateOf(start);private set
    var bars by mutableDoubleStateOf(bars);private set
    fun span(song:Song)=max(1L,((if(song.meter==0)RATE.toDouble() else song.beatFrames*song.beats)*bars).roundToLong())
    fun seek(frame:Long){start=frame.coerceIn(0,lastFrame)}
    fun transform(panFraction:Double,zoom:Double,anchor:Double,s:Song){
        val before=span(s)
        bars=(bars/zoom.coerceIn(.1,10.0)).coerceIn(.25,16.0)
        seek((start+(before-span(s))*anchor-panFraction*before).roundToLong())
    }
}
internal enum class Handle{MOVE,LEFT,RIGHT,FADE_IN,FADE_OUT,PIANO,PAN}
internal data class ClipPreview(val source:Clip,val lane:Int,val start:Long,val end:Long,val fadeIn:Long,val fadeOut:Long)
internal fun Modifier.pinchTimeline(view:Viewport,s:Song,labelPixels:Float,enabled:Boolean)=pointerInput(view,s.meter,s.bpm,enabled,labelPixels){
    if(!enabled)return@pointerInput
    awaitEachGesture{
        awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
        do{
            val e=awaitPointerEvent(PointerEventPass.Initial)
            if(e.changes.count{it.pressed&&it.previousPressed}>=2){
                val width=(size.width-labelPixels).coerceAtLeast(1f)
                val anchor=((e.calculateCentroid(useCurrent=false).x-labelPixels)/width).coerceIn(0f,1f)
                view.transform(e.calculatePan().x/width.toDouble(),e.calculateZoom().toDouble(),anchor.toDouble(),s)
                e.changes.forEach{it.consume()}
            }
        }while(e.changes.any{it.pressed})
    }
}
@Composable internal fun TimelineLane(vm:Studio,lane:Int,view:Viewport,grid:Int,head:Long,modifier:Modifier,
    laneBounds:Map<Int,Rect>,fades:Boolean,preview:ClipPreview?,setPreview:(ClipPreview?)->Unit,openEditor:()->Unit){
    val s=vm.song;val start=view.start;val span=view.span(s)
    val segments=remember(s.clips,s.base,lane,start,span){
        if(lane==7)s.base?.takeIf{start<it.frames}?.let{listOf(Clip(id=it.file,file=it.file,track=7,at=0,offset=0,length=it.frames,label=it.label))}.orEmpty()
        else s.clips.filter{it.track==lane&&it.at<start+span&&it.at+it.length>start}
    }
    val peaks by produceState<Map<String,List<Pair<Float,Float>>>>(emptyMap(),segments,start,span,vm.dir){
        kotlinx.coroutines.delay(55)
        value=withContext(Dispatchers.IO){segments.associate{c->
            val a=max(start,c.at);val b=min(start+span,c.at+c.length)
            c.id to runCatching{WavePeaks.view(File(vm.dir,c.file),c.offset+a-c.at,b-a,if(lane==7)2 else 1)}.getOrDefault(emptyList())}}
    }
    var notePreview by remember{mutableStateOf<Pair<Piano,Int>?>(null)}
    val activePreview by rememberUpdatedState(setPreview)
    val haptics=androidx.compose.ui.platform.LocalHapticFeedback.current
    val latestEditor by rememberUpdatedState(openEditor)
    fun select(c:Clip,pos:Long){vm.select(c.track,c);vm.cursor=pos.coerceIn(c.at,c.at+c.length-1)}
    BoxWithConstraints(modifier.semantics{contentDescription=trackName(lane)+tr(R.string.ui_linea_de_tiempo)}
        .pointerInput(view,s,grid,vm.idle,fades){
            if(!vm.idle)return@pointerInput
            awaitEachGesture{
                val down=awaitFirstDown(requireUnconsumed=false)
                val initial=view.start;val duration=view.span(s);val unit=duration.toDouble()/size.width.coerceAtLeast(1)
                val at=(initial+down.position.x*unit).toLong().coerceIn(0,lastFrame)
                val c=s.clips.lastOrNull{it.track==lane&&at in it.at until it.at+it.length}
                val n=if(lane==5&&s.meter!=0)s.noteAt(at) else null
                var mode:Handle?=null;var result:ClipPreview?=null;var newBeats=n?.beats?:0
                var px=down.position.x;var cancelled=false
                var pending:PointerEvent?=null
                if(c!=null){
                    // Wait for the deadline even if the finger never sends a move event.
                    pending=withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis){
                        var event:PointerEvent
                        do{
                            event=awaitPointerEvent()
                            val p=event.changes.first()
                        }while(event.changes.size==1 && p.pressed && !p.isConsumed &&
                            (p.position-down.position).getDistance()<=viewConfiguration.touchSlop)
                        event
                    }
                    if(pending==null){
                        mode=Handle.MOVE;vm.select(lane,c)
                        haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        activePreview(ClipPreview(c,lane,c.at,c.at+c.length,c.fadeIn,c.fadeOut))
                    }
                }
                while(true){
                    val e=pending?:awaitPointerEvent();pending=null
                    val p=e.changes.firstOrNull{it.id==down.id}?:break
                    if(e.changes.size>1||p.isConsumed){cancelled=true;break}
                    val dx=p.position.x-down.position.x;val dy=p.position.y-down.position.y
                    if(!p.pressed){
                        if(mode==null){vm.select(lane,c);vm.cursor=at}
                        break
                    }
                    if(mode==null&&max(abs(dx),abs(dy))>viewConfiguration.touchSlop){
                        val horizontal=abs(dx)>abs(dy)
                        val edgeWidth=if(c==null)0.0 else min(48.dp.toPx().toDouble(),c.length/unit*.5)
                        val left=c!=null&&abs((c.at-at)/unit)<=edgeWidth
                        val right=c!=null&&abs((c.at+c.length-at)/unit)<=edgeWidth
                        mode=when{
                            horizontal&&c!=null&&c.id==vm.selected&&(left||right)->if(fades){
                                if(left)Handle.FADE_IN else Handle.FADE_OUT
                            }else if(left)Handle.LEFT else Handle.RIGHT
                            horizontal&&n!=null->Handle.PIANO
                            horizontal->Handle.PAN
                            else->null
                        }
                        if(mode==null){cancelled=true;break}
                        if(mode!=Handle.PAN){vm.select(lane,c);vm.cursor=at}
                    }
                    val action=mode?:continue
                    p.consume()
                    if(action==Handle.PAN){view.transform((p.position.x-px)/size.width.toDouble(),1.0,0.0,s);px=p.position.x;continue}
                    val delta=(dx*unit).roundToLong()
                    if(action==Handle.PIANO&&n!=null){
                        newBeats=(n.beats+(delta/s.beatFrames).roundToInt()).coerceIn(1,vm.noteLimit(n));notePreview=n to newBeats;continue
                    }
                    if(c!=null){
                        val finish=c.at+c.length
                        val rootY=(laneBounds[lane]?.top?:0f)+p.position.y
                        val target=if(action==Handle.MOVE)laneBounds.entries.firstOrNull{it.key in 0..4&&rootY>=it.value.top&&rootY<it.value.bottom}?.key?:lane else lane
                        val moved=if(abs(dx)<viewConfiguration.touchSlop)c.at else snapFrame(c.at+delta,s,grid)
                        result=ClipPreview(c,target,
                            when(action){Handle.MOVE->moved;Handle.LEFT->(c.at+delta).coerceIn(max(0,c.at-c.offset),finish-1);else->c.at},
                            when(action){Handle.MOVE->moved+c.length;Handle.RIGHT->max(c.at+1,finish+delta);else->finish},
                            if(action==Handle.FADE_IN)(c.fadeIn+delta).coerceIn(0,c.length) else c.fadeIn,
                            if(action==Handle.FADE_OUT)(c.fadeOut-delta).coerceIn(0,c.length) else c.fadeOut)
                        activePreview(result)
                    }
                }
                if(!cancelled){
                    if(mode==Handle.PIANO&&n!=null)vm.resizeNote(n,newBeats)
                    result?.let{r->when(mode){
                        Handle.MOVE->vm.move(r.source,r.start,r.lane)
                        Handle.LEFT->vm.trim(r.source,r.start,true)
                        Handle.RIGHT->vm.trim(r.source,r.end,false)
                        Handle.FADE_IN,Handle.FADE_OUT->vm.edit(r.source.copy(fadeIn=r.fadeIn,fadeOut=r.fadeOut))
                        else->Unit
                    }}
                }
                activePreview(null);notePreview=null
            }
        }){
        val width=maxWidth
        Canvas(Modifier.fillMaxSize()){
            fun x(t:Long)=((t-start).toDouble()/span*size.width).toFloat()
            val bar=if(s.meter==0)RATE.toDouble() else s.beatFrames*s.beats
            for(i in floor(start/bar).toLong()..ceil((start+span)/bar).toLong()){
                val xx=x((i*bar).roundToLong());drawLine(Grid,Offset(xx,0f),Offset(xx,size.height),1.dp.toPx())
            }
            for(c in segments){
                val a=x(max(start,c.at));val b=x(min(start+span,c.at+c.length));val selected=c.id==vm.selected
                val color=if(selected)Aqua else Muted
                drawRect(color.copy(alpha=.23f),Offset(a,2f),Size(max(1f,b-a),size.height-4))
                val data=peaks[c.id].orEmpty()
                data.forEachIndexed{i,p->val xx=a+(b-a)*i/100;drawLine(color,Offset(xx,size.height/2-max(.5f,p.second*size.height*.46f)),Offset(xx,size.height/2-min(-.5f,p.first*size.height*.46f)),max(1f,(b-a)/110))}
                if(selected){
                    val tint=if(fades)Gold else Aqua
                    for((edge,sign) in listOf(c.at to 1f,c.at+c.length to -1f)){
                        val xx=x(edge)
                        val w=min(14.dp.toPx(),(x(c.at+c.length)-x(c.at))*.45f)
                        drawRect(tint,Offset(if(sign>0)xx else xx-w,2.dp.toPx()),Size(w,size.height-4.dp.toPx()))
                        val center=xx+sign*w*.5f
                        if(fades)drawLine(Paper,Offset(center-sign*w*.32f,size.height*.64f),Offset(center+sign*w*.32f,size.height*.36f),2.dp.toPx())
                        else drawLine(Paper,Offset(center,size.height*.32f),Offset(center,size.height*.68f),2.dp.toPx())
                    }
                    if(fades){
                        drawLine(Gold,Offset(x(c.at),size.height*.85f),Offset(x(c.at+c.fadeIn),3f),2.dp.toPx())
                        drawLine(Gold,Offset(x(c.at+c.length-c.fadeOut),3f),Offset(x(c.at+c.length),size.height*.85f),2.dp.toPx())
                    }
                }
            }
            if(preview!=null&&preview.lane==lane){
                val a=x(preview.start);val b=x(preview.end)
                drawRect(Aqua.copy(alpha=.42f),Offset(a,1f),Size((b-a).coerceAtLeast(1f),size.height-2))
                drawLine(Gold,Offset(a,size.height),Offset(x(preview.start+preview.fadeIn),1f),2.dp.toPx())
                drawLine(Gold,Offset(x(preview.end-preview.fadeOut),1f),Offset(b,size.height),2.dp.toPx())
            }
            if(lane==6&&s.meter!=0&&s.click){
                for(i in floor(start/s.beatFrames).toLong()..ceil((start+span)/s.beatFrames).toLong()){
                    val xx=x((i*s.beatFrames).roundToLong());val height=if(i%s.beats==0L).6f else .28f
                    drawLine(Gold,Offset(xx,size.height*(1-height)/2),Offset(xx,size.height*(1+height)/2),2.dp.toPx())
                }
            }
            if(s.loop.enabled)for(mark in listOf(s.loop.a,s.loop.b)){
                if(mark in start..start+span)drawLine(Gold,Offset(x(mark),0f),Offset(x(mark),size.height),1.5.dp.toPx())
            }
            if(head in start..start+span)drawLine(Coral,Offset(x(head),0f),Offset(x(head),size.height),2.dp.toPx())
        }
        if(vm.idle&&lane in 0..4)for(c in segments)key(c.id){
            val begin=max(start,c.at);val end=min(start+span,c.at+c.length)
            val step=if(s.meter==0)RATE/10.0 else s.beatFrames
            Box(Modifier.offset(x=width*((begin-start).toFloat()/span)).width(width*((end-begin).toFloat()/span)).fillMaxHeight().semantics{
                contentDescription=c.label+", "+trackName(lane)+", "+timeLabel(c.at)+", "+timeLabel(c.length)
                selected=c.id==vm.selected
                onClick(tr(R.string.ui_seleccionar_toma)){select(c,if(vm.cursor in c.at until c.at+c.length)vm.cursor else c.at);true}
                customActions=listOf(
                    CustomAccessibilityAction(tr(R.string.ui_mover_un_paso_atras)){vm.move(c,c.at-step.roundToLong(),lane);true},
                    CustomAccessibilityAction(tr(R.string.ui_mover_un_paso_adelante)){vm.move(c,c.at+step.roundToLong(),lane);true},
                    CustomAccessibilityAction(tr(R.string.ui_recortar)){select(c,vm.cursor);latestEditor();true},
                    CustomAccessibilityAction(tr(R.string.ui_dividir)){select(c,if(vm.cursor in c.at+1 until c.at+c.length)vm.cursor else c.at+c.length/2);vm.cut(2);true},
                    CustomAccessibilityAction(tr(R.string.ui_duplicar)){vm.duplicate(c);true}
                )+listOf(-1,1).filter{lane+it in 0..4}.map{d->CustomAccessibilityAction(trackName(lane+d)){vm.move(c,c.at,lane+d);true}}
            })
        }
        if(lane==5&&s.meter!=0)for(n in s.notes){
            val at=s.frame(n.bar,n.beat);val beats=notePreview?.takeIf{it.first==n}?.second?:n.beats
            val end=s.frame(n.bar,n.beat+beats)
            if(end<=start||at>=start+span)continue
            val a=max(at,start);val b=min(end,start+span)
            val name=if(n.chord)s.chordName(n.degree) else s.noteName(n.degree)
            Box(Modifier.align(Alignment.CenterStart).offset(x=width*((a-start).toFloat()/span)).width(width*((b-a).toFloat()/span)).heightIn(min=30.dp).background(Gold.copy(alpha=.22f)).semantics{
                contentDescription=name+", "+beatCount(beats)
                onClick(tr(if(n.chord)R.string.select_chord else R.string.ui_seleccionar_nota)){if(vm.idle){vm.select(5);vm.cursor=at};vm.idle}
                customActions=listOf(CustomAccessibilityAction(tr(R.string.ui_alargar_un_pulso)){vm.resizeNote(n,n.beats+1);true},CustomAccessibilityAction(tr(R.string.ui_acortar_un_pulso)){vm.resizeNote(n,n.beats-1);true})
            }){
                Text(name,color=Gold,fontSize=12.sp,maxLines=1,softWrap=false)
                if(end<=start+span)Box(Modifier.align(Alignment.CenterEnd).width(4.dp).height(27.dp).background(Gold))
            }
        }
    }
}
private fun Modifier.matchNoteHeight()=height(27.dp)
