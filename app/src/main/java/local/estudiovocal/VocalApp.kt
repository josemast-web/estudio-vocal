package local.estudiovocal
import android.app.Application
import android.content.Context
import androidx.annotation.StringRes

class VocalApp:Application(){
    val library by lazy{Library(this)}
    val studio by lazy{Studio(this)}
    internal val backups by lazy{AutomaticBackups(this)}
    override fun attachBaseContext(base:Context){super.attachBaseContext(base);instance=this}
    companion object{internal lateinit var instance:VocalApp;private set}
}
internal fun tr(@StringRes id:Int,vararg args:Any):String =
    if(args.isEmpty())VocalApp.instance.getString(id) else VocalApp.instance.getString(id,*args)
