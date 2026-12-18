package local.estudiovocal

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable internal fun StudioDialog(title:String,close:()->Unit,action:String,icon:ImageVector,
    enabled:Boolean,apply:()->Unit,content:@Composable ColumnScope.()->Unit){
    Dialog(close,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.padding(12.dp).widthIn(max=480.dp).fillMaxWidth(),shape=RoundedCornerShape(24.dp),color=Paper){
            Column{
                Row(Modifier.padding(start=20.dp,end=6.dp,top=6.dp),verticalAlignment=Alignment.CenterVertically){
                    Text(title,Modifier.weight(1f).semantics{heading()},color=Ink,fontSize=23.sp,fontWeight=FontWeight.Bold)
                    IconAction(StudioIcons.Close,tr(R.string.ui_cerrar),close)
                }
                Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState()).padding(horizontal=18.dp,vertical=8.dp),
                    verticalArrangement=Arrangement.spacedBy(14.dp),content=content)
                Button(apply,Modifier.fillMaxWidth().padding(start=18.dp,end=18.dp,top=8.dp,bottom=18.dp).heightIn(min=50.dp),
                    enabled=enabled,shape=RoundedCornerShape(14.dp)){
                    Icon(icon,null,Modifier.size(21.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(action,fontWeight=FontWeight.SemiBold,fontSize=16.sp)
                }
            }
        }
    }
}

@Composable internal fun ToolSelector(labels:List<String>,icons:List<ImageVector>,selection:Int,enabled:Boolean=true,choose:(Int)->Unit){
    Row(Modifier.fillMaxWidth().selectableGroup().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(7.dp)){
        labels.forEachIndexed{i,label->
            val active=i==selection
            val tint=if(active)Paper else Ink
            Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(if(active)Aqua else Panel)
                .selectable(active,enabled=enabled,role=Role.RadioButton){choose(i)}.padding(vertical=11.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp,Alignment.CenterVertically)){
                Icon(icons[i],null,Modifier.size(24.dp),tint=tint)
                Text(label,color=tint,fontSize=15.sp,fontWeight=FontWeight.SemiBold,lineHeight=18.sp)
            }
        }
    }
}
