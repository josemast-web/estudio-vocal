package local.estudiovocal
import android.app.*
import android.content.*
import android.os.IBinder

class CaptureService:Service(){
    companion object{
        
        fun attach(ctx:Context){ctx.startForegroundService(Intent(ctx,CaptureService::class.java))}
        fun detach(ctx:Context){ctx.stopService(Intent(ctx,CaptureService::class.java))}
    }
    private val session get()=(application as VocalApp).studio
    override fun onBind(i:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        val manager=getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("tomas",tr(R.string.ui_grabacion_de_voces),NotificationManager.IMPORTANCE_LOW))
        val open=PendingIntent.getActivity(this,1,Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE)
        val stop=PendingIntent.getService(this,2,Intent(this,CaptureService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)
        val notification=Notification.Builder(this,"tomas").setSmallIcon(R.drawable.microphone).setContentTitle(tr(R.string.ui_estudio_vocal_esta_grabando))
            .setContentText(tr(R.string.ui_toca_para_volver_a_la_sesion)).setOngoing(true).setContentIntent(open)
            .addAction(Notification.Action.Builder(null,tr(R.string.ui_finalizar_toma),stop).build()).build()
        startForeground(21,notification)
        if(intent?.action=="stop"){session.stop();stopSelf()}else{session.startFromService();if(!session.recording)stopSelf()}
        return START_NOT_STICKY
    }
    override fun onTaskRemoved(rootIntent:Intent?){session.stop();stopSelf();super.onTaskRemoved(rootIntent)}
}
