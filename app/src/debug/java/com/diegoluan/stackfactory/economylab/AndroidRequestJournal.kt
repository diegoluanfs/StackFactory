package com.diegoluan.stackfactory.economylab

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

/** UID-specific journal in noBackupFilesDir, no token or real wallet data. */
internal class AndroidRequestJournal(context: Context, namespace: String): RequestJournal {
    init { require(namespace.matches(Regex("[a-zA-Z0-9_-]{1,80}"))) }
    private val folder=File(context.noBackupFilesDir,"economy-lab/$namespace").apply { check(isDirectory || mkdirs()) }
    private fun file(uid: String): AtomicFile { require(uid.matches(Regex("[A-Za-z0-9_-]{1,128}")));return AtomicFile(File(folder,"$uid.json")) }
    @Synchronized override fun read(uid: String): PendingCommand? {
        val f=file(uid); val bytes=try{f.readFully()}catch(e:FileNotFoundException){if(f.baseFile.exists() || File(f.baseFile.path+".bak").exists())throw e;return null}
        check(bytes.size<=8192); val j=JSONObject(String(bytes,Charsets.UTF_8));val body=j.getString("body");val requestId=j.getString("requestId")
        check(j.getString("uid")==uid && JSONObject(body).getString("requestId")==requestId)
        return PendingCommand(uid,requestId,body)
    }
    @Synchronized override fun save(command: PendingCommand) {
        check(read(command.uid)==null);val f=file(command.uid);val stream=f.startWrite()
        try { stream.write(JSONObject().put("uid",command.uid).put("requestId",command.requestId).put("body",command.body).toString().toByteArray(Charsets.UTF_8));f.finishWrite(stream) }catch(e:Exception){f.failWrite(stream);throw e}
        check(read(command.uid)==command)
    }
    @Synchronized override fun clear(command: PendingCommand) { check(read(command.uid)==command);file(command.uid).delete();check(read(command.uid)==null) }
}
