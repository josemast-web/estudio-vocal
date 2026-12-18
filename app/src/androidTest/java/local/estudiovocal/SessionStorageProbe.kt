package local.estudiovocal

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

internal fun Instrumentation.checkSessionStorage(){
    val report=StringBuilder()
    val library=(targetContext.applicationContext as VocalApp).library
    val isolated=mutableListOf<File>()
    try{
        check(targetContext.packageName.endsWith(".prueba"))
        val song=Song(name="Copias de prueba")
        val folder=library.create(song).also(isolated::add)
        val neighbor=library.create(Song(name="Sesión que se conserva")).also(isolated::add)
        val frames=960
        fun wave():String{
            val file=File(folder,uuid()+".wav")
            val pcm=ByteBuffer.allocate(44+2*frames).order(ByteOrder.LITTLE_ENDIAN)
            pcm.put("RIFF".toByteArray()).putInt(36+2*frames).put("WAVEfmt ".toByteArray())
                .putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(2*RATE).putShort(2).putShort(16)
                .put("data".toByteArray()).putInt(2*frames)
            file.writeBytes(pcm.array())
            return file.name
        }
        val current=Clip(file=wave(),track=0,at=0,offset=0,length=frames.toLong())
        val undo=current.copy(file=wave())
        val redo=current.copy(file=wave())
        val orphan=wave()
        val expected=Triple(song.copy(clips=listOf(current)),listOf(song.copy(clips=listOf(undo))),
            listOf(song.copy(clips=listOf(redo))))
        library.saveState(folder,expected.first,expected.second,expected.third)
        val dest=ByteArrayOutputStream()
        val started=CountDownLatch(1)
        val deletion=FutureTask{started.countDown();library.deleteSession(folder)}
        library.withArchive(folder){snapshot->
            Thread(deletion).start()
            check(started.await(3,TimeUnit.SECONDS) && !deletion.isDone)
            snapshot.write(dest){}
        }
        check(deletion.get(3,TimeUnit.SECONDS) && !folder.exists() && neighbor in library.sessionFolders())
        check(runCatching{library.deleteSession(folder)}.isFailure)
        report.appendLine("Eliminar espera a que termine la copia, borra su carpeta y deja intacta la sesión vecina.")
        val bytes=dest.toByteArray()
        val entries=ZipInputStream(bytes.inputStream()).use{zip->
            generateSequence{zip.nextEntry}.map{it.name}.toSet()
        }
        check(entries==setOf("sesion.json",current.file,undo.file,redo.file) && orphan !in entries)
        val restored=library.restore(bytes.inputStream()).also(isolated::add)
        check(library.savedState(restored)==expected)
        report.appendLine("ZIP recuperable con tomas e historiales; excluye huérfanos y tolera el borrado durante la copia.")
        finish(Activity.RESULT_OK,Bundle().apply{putString("stream",report.toString()+"STORAGE_OK")})
    }catch(t:Throwable){
        finish(Activity.RESULT_CANCELED,Bundle().apply{putString("stream",report.toString()+t.stackTraceToString())})
    }finally{
        isolated.forEach{if(it.exists())library.deleteSession(it)}
    }
}
