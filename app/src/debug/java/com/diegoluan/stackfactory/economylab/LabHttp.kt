package com.diegoluan.stackfactory.economylab

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Only fixed loopback destinations; no redirects, proxies, production endpoints or token logging. */
internal object LabHttp {
    private val paths=mapOf("/v1/factory" to 8787,"/v1/account" to 8787,"/v1/catalog" to 8787,"/v1/quote" to 8787,"/v1/commands" to 8787,
        "/v1/workers/catalog" to 8787,"/v1/workers" to 8787,"/v1/workers/hire" to 8787,
        "/identitytoolkit.googleapis.com/v1/accounts:signUp?key=demo-api-key" to 9099,
        "/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=demo-api-key" to 9099)
    fun request(path: String, token: String? = null, body: String? = null): String {
        val port=paths[path] ?: throw IllegalArgumentException("LAB_ROUTE_REQUIRED")
        require(token==null || token.matches(Regex("[A-Za-z0-9._~-]{1,8192}")))
        val bytes=body?.toByteArray(Charsets.UTF_8); require(bytes==null || bytes.size<=4096)
        val c=URL("http://127.0.0.1:$port$path").openConnection(java.net.Proxy.NO_PROXY) as HttpURLConnection
        try {
            c.instanceFollowRedirects=false; c.connectTimeout=5000; c.readTimeout=30000; c.useCaches=false
            c.requestMethod=if(body==null) "GET" else "POST"
            c.setRequestProperty("Accept","application/json")
            // Avoid reusing a stale connection across the local ADB reverse tunnel.
            c.setRequestProperty("Connection","close")
            token?.let { c.setRequestProperty("Authorization","Bearer $it") }
            if(bytes!=null) { c.doOutput=true; c.setRequestProperty("Content-Type","application/json; charset=utf-8"); c.setFixedLengthStreamingMode(bytes.size); c.outputStream.use { it.write(bytes) } }
            val status=c.responseCode; if(status!=200) throw HttpFailure(status)
            if(c.contentType?.substringBefore(';')?.trim()?.lowercase()!="application/json") throw IOException("INVALID_RESPONSE_TYPE")
            val out=ByteArrayOutputStream(); c.inputStream.use { input -> val buf=ByteArray(4096); while(true) {val n=input.read(buf);if(n<0)break;if(out.size()+n>65536)throw IOException("RESPONSE_TOO_LARGE");out.write(buf,0,n)} }
            return out.toString("UTF-8")
        } finally { c.disconnect() }
    }
}
