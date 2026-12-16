package com.diegoluan.stackfactory.economylab

import android.content.Context
import android.util.AtomicFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException

/** Debug only, UID and namespace scoped, private no-backup storage. */
internal class AndroidSnapshotStore(context: Context, namespace: String): SnapshotStore {
    init { require(namespace.matches(Regex("[A-Za-z0-9_-]{1,80}"))) }
    private val folder=File(context.noBackupFilesDir,"economy-lab-snapshots/$namespace").apply { check(isDirectory || mkdirs()) }
    private fun file(uid:String)=AtomicFile(File(folder,"${snapshotUid(uid)}.bin"))
    @Synchronized override fun read(uid:String):AccountSnapshot? {
        val f=file(uid)
        val input=try{f.openRead()}catch(e:FileNotFoundException){
            if(f.baseFile.exists() || File(f.baseFile.path+".bak").exists() || File(f.baseFile.path+".new").exists())throw e
            return null
        }
        val bytes=input.use { stream ->
            val out=ByteArrayOutputStream();val buf=ByteArray(1024)
            while(true){val n=stream.read(buf);if(n<0)break;check(out.size()+n<=SnapshotCodec.maxBytes);out.write(buf,0,n)}
            out.toByteArray()
        }
        return SnapshotCodec.decode(uid,bytes)
    }
    @Synchronized override fun write(uid:String,snapshot:AccountSnapshot) {
        val data=SnapshotCodec.encode(uid,snapshot);val f=file(uid);val stream=f.startWrite()
        try{stream.write(data);f.finishWrite(stream)}catch(e:Exception){f.failWrite(stream);throw e}
        check(read(uid)==snapshot) { "CACHE_WRITE_VERIFICATION_FAILED" }
    }
}
