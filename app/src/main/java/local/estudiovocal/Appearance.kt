package local.estudiovocal

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

internal class Palette(val ink:Color,val paper:Color,val panel:Color,val grid:Color,val aqua:Color,val gold:Color,val coral:Color,val muted:Color,val dark:Boolean)

private val DarkPalette=Palette(Color(0xffE5EDF0),Color(0xff17242B),Color(0xff20333B),Color(0xff748E97),
    Color(0xff91D7DC),Color(0xffEAD096),Color(0xffFF9A91),Color(0xffABC2C8),true)
// Accents are darker than in the dark palette so text keeps its contrast on a light background.
private val LightPalette=Palette(Color(0xff17242B),Color(0xffF5F8F9),Color(0xffE2EBEE),Color(0xff6F858C),
    Color(0xff0B6F78),Color(0xff7A5A08),Color(0xffB3332A),Color(0xff4F636A),false)

/** Theme choice: 0 follows the system, 1 light, 2 dark. Read through snapshot state so the whole UI redraws when it changes. */
internal object Appearance{
    const val SYSTEM=0;const val LIGHT=1;const val DARK=2
    var mode by mutableIntStateOf(SYSTEM);private set
    private var systemDark by mutableStateOf(true)
    val palette get()=if(mode==LIGHT||(mode==SYSTEM&&!systemDark))LightPalette else DarkPalette
    private fun prefs(ctx:Context)=ctx.getSharedPreferences("apariencia",Context.MODE_PRIVATE)
    fun load(ctx:Context){
        mode=prefs(ctx).getInt("modo",SYSTEM).coerceIn(SYSTEM,DARK)
        systemDark=(ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)!=Configuration.UI_MODE_NIGHT_NO
    }
    fun set(ctx:Context,m:Int){mode=m.coerceIn(SYSTEM,DARK);prefs(ctx).edit().putInt("modo",mode).apply()}
}

internal val Ink get()=Appearance.palette.ink
internal val Paper get()=Appearance.palette.paper
internal val Panel get()=Appearance.palette.panel
internal val Grid get()=Appearance.palette.grid
internal val Aqua get()=Appearance.palette.aqua
internal val Gold get()=Appearance.palette.gold
internal val Coral get()=Appearance.palette.coral
internal val Muted get()=Appearance.palette.muted
