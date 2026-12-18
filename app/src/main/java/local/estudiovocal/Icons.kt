package local.estudiovocal

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Own 24×24 line icons: no extra dependency and the build keeps working offline.
private fun icon(name:String,stroke:String="",fill:String="")=ImageVector.Builder(name,24.dp,24.dp,24f,24f).apply{
    if(fill.isNotEmpty())addPath(addPathNodes(fill),fill=SolidColor(Color.Black))
    if(stroke.isNotEmpty())addPath(addPathNodes(stroke),stroke=SolidColor(Color.Black),strokeLineWidth=2f,
        strokeLineCap=StrokeCap.Round,strokeLineJoin=StrokeJoin.Round)
}.build()

internal object StudioIcons{
    val Close=icon("close","M6,6l12,12 M6,18L18,6")
    val Wave=icon("wave","M2,10v4 M6,6v12 M10,3v18 M14,8v8 M18,5v10 M22,10v4")
    val Down=icon("down","M6,9l6,6l6,-6")
    val Check=icon("check","M4,12l5,5l11,-11")
    val Tuning=icon("tuning","M6,3v7a6,6 0 0,0 12,0V3 M12,16v6 M4,3h4 M16,3h4")
    val Voices=icon("voices","M4,21v-2a5,5 0 0,1 5,-5h2a5,5 0 0,1 5,5v2 M6,7a4,4 0 1,0 8,0a4,4 0 1,0 -8,0 M17,4a3.5,3.5 0 0,1 0,7 M18,14q4,1 4,6")
    val Music=icon("music","M9,17V6L20,3v12 M9,10l11,-3 M9,17a3.5,3 0 1,1 -7,0a3.5,3 0 1,1 7,0 M20,15a3.5,3 0 1,1 -7,0a3.5,3 0 1,1 7,0")
    val Play=icon("play",fill="M8,5v14l11,-7z")
    val Stop=icon("stop",fill="M6,6h12v12h-12z")
    val Record=icon("record",fill="M5,12a7,7 0 1,0 14,0a7,7 0 1,0 -14,0z")
    val ToStart=icon("start",fill="M5,5h2.5v14h-2.5z M19,5v14l-10,-7z")
    val Loop=icon("loop","M4,12v-2a3,3 0 0,1 3,-3h12 M16,4l3,3l-3,3 M20,12v2a3,3 0 0,1 -3,3h-12 M8,20l-3,-3l3,-3")
    val Undo=icon("undo","M9,13l-5,-5l5,-5 M4,8h10a6,6 0 0,1 0,12h-4")
    val Redo=icon("redo","M15,13l5,-5l-5,-5 M20,8h-10a6,6 0 0,0 0,12h4")
    val Export=icon("export","M12,15v-11 M7,9l5,-5l5,5 M5,14v4a2,2 0 0,0 2,2h10a2,2 0 0,0 2,-2v-4")
    val Folder=icon("folder","M3,7a2,2 0 0,1 2,-2h4l2,2h8a2,2 0 0,1 2,2v8a2,2 0 0,1 -2,2h-14a2,2 0 0,1 -2,-2z")
    val Help=icon("help","M3,12a9,9 0 1,0 18,0a9,9 0 1,0 -18,0 M9.5,9.5a2.5,2.5 0 1,1 3.5,2.3c-0.6,0.3 -1,0.8 -1,1.5v0.5 M12,17v0.01")
    val More=icon("more",fill="M10.5,5a1.5,1.5 0 1,0 3,0a1.5,1.5 0 1,0 -3,0z M10.5,12a1.5,1.5 0 1,0 3,0a1.5,1.5 0 1,0 -3,0z M10.5,19a1.5,1.5 0 1,0 3,0a1.5,1.5 0 1,0 -3,0z")
    val ZoomIn=icon("zoom_in","M4,10a6,6 0 1,0 12,0a6,6 0 1,0 -12,0 M14.5,14.5l5.5,5.5 M7,10h6 M10,7v6")
    val ZoomOut=icon("zoom_out","M4,10a6,6 0 1,0 12,0a6,6 0 1,0 -12,0 M14.5,14.5l5.5,5.5 M7,10h6")
    val Previous=icon("previous","M15,5l-7,7l7,7")
    val Next=icon("next","M9,5l7,7l-7,7")
    val Mic=icon("mic","M9,6a3,3 0 0,1 6,0v5a3,3 0 0,1 -6,0z M5,11a7,7 0 0,0 14,0 M12,18v3 M8,21h8")
    val Volume=icon("volume","M4,9h4l5,-4v14l-5,-4h-4z M16,9a4,4 0 0,1 0,6 M18.5,6.5a7.5,7.5 0 0,1 0,11")
    val Muted=icon("muted","M4,9h4l5,-4v14l-5,-4h-4z M16,9l5,6 M21,9l-5,6")
    val Solo=icon("solo","M4,16v-4a8,8 0 0,1 16,0v4 M4,15h3v5h-3z M17,15h3v5h-3z")
    val Mixer=icon("mixer","M6,4v16 M12,4v16 M18,4v16 M4,14h4 M10,8h4 M16,16h4")
    val Calibrate=icon("calibrate","M3,17a9,9 0 1,1 18,0 M12,17l4.5,-5.5 M3,17h18")
    val Edit=icon("edit","M4,20h4l10.5,-10.5l-4,-4l-10.5,10.5z M13,7l4,4")
    val Cut=icon("cut","M3,6a3,3 0 1,0 6,0a3,3 0 1,0 -6,0 M3,18a3,3 0 1,0 6,0a3,3 0 1,0 -6,0 M8.2,7.7l11.8,10.3 M8.2,16.3l11.8,-10.3")
    val Delete=icon("delete","M4,7h16 M10,11v6 M14,11v6 M6,7l1,12a2,2 0 0,0 2,2h6a2,2 0 0,0 2,-2l1,-12 M9,7v-3h6v3")
    val Copy=icon("copy","M9,9h11v11h-11z M15,9v-5h-11v11h5")
    val Theme=icon("theme","M3,12a9,9 0 1,0 18,0a9,9 0 1,0 -18,0",fill="M12,3a9,9 0 0,1 0,18z")
    val Effects=icon("effects","M10,3l2,5l5,2l-5,2l-2,5l-2,-5l-5,-2l5,-2z M18,14l1,2.5l2.5,1l-2.5,1l-1,2.5l-1,-2.5l-2.5,-1l2.5,-1z")
}

/**
 * Icon-only control with a tooltip. With [toggled] it is announced as a switch (on/off), so its state
 * never depends on colour alone. [onLongClick] adds a secondary action; such buttons skip the tooltip,
 * which would otherwise take the long press.
 */
@OptIn(ExperimentalMaterial3Api::class,ExperimentalFoundationApi::class)
@Composable internal fun IconAction(icon:ImageVector,label:String,onClick:()->Unit,enabled:Boolean=true,
    toggled:Boolean?=null,tint:Color=Ink,size:Dp=24.dp,onLongClick:(()->Unit)?=null,longLabel:String?=null){
    val on=toggled==true
    val button=@Composable{
        Box(Modifier.size(48.dp).clip(CircleShape).background(if(on)Aqua.copy(alpha=.18f)else Color.Transparent)
            .combinedClickable(enabled=enabled,role=if(toggled!=null)Role.Switch else Role.Button,
                onLongClickLabel=longLabel,onLongClick=onLongClick,onClick=onClick)
            .semantics{if(toggled!=null)toggleableState=ToggleableState(on)},contentAlignment=Alignment.Center){
            Icon(icon,label,Modifier.size(size),tint=if(!enabled)Grid else if(on)Aqua else tint)
        }
    }
    if(onLongClick!=null)button()
    else TooltipBox(TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),{PlainTooltip{Text(label)}},rememberTooltipState()){button()}
}
