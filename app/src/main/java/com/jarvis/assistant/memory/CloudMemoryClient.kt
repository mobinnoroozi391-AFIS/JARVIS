package com.jarvis.assistant.memory
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
data class PairingResult(val deviceId:String,val token:String,val expiresAt:Long)
class CloudMemoryClient(context:Context){
 private val prefs=context.getSharedPreferences("jarvis_cloud_memory",Context.MODE_PRIVATE)
 fun configure(workerBaseUrl:String,pairingCode:String){prefs.edit().putString("base_url",workerBaseUrl.trim().trimEnd('/')).putString("pairing_code",pairingCode.trim()).apply()}
 fun isPaired()=!prefs.getString("token",null).isNullOrBlank()
 suspend fun pair(deviceLabel:String):Result<PairingResult> = withContext(Dispatchers.IO){runCatching{
  val base=requireNotNull(prefs.getString("base_url",null)){"Worker URL not configured"};val code=requireNotNull(prefs.getString("pairing_code",null)){"Pairing code not configured"}
  val deviceId=prefs.getString("device_id",null)?:java.util.UUID.randomUUID().toString()
  val o=request("$base/v1/pair","POST",JSONObject().put("pairingCode",code).put("deviceId",deviceId).put("label",deviceLabel).toString(),null)
  val r=PairingResult(o.getString("deviceId"),o.getString("token"),o.getLong("expiresAt"))
  prefs.edit().putString("device_id",r.deviceId).putString("token",r.token).remove("pairing_code").apply();r
 }}
 suspend fun upload(items:List<StoredMemory>):Result<Int> = withContext(Dispatchers.IO){runCatching{
  require(items.size<=100){"Maximum batch is 100"};val base=requireNotNull(prefs.getString("base_url",null));val token=requireNotNull(prefs.getString("token",null))
  val arr=JSONArray();items.forEach{arr.put(JSONObject().put("id",it.id).put("kind",it.kind).put("text",it.text).put("createdAt",it.createdAt).put("updatedAt",it.updatedAt))}
  request("$base/v1/memories","POST",JSONObject().put("items",arr).toString(),token).optInt("accepted")
 }}
 suspend fun download(since:Long,limit:Int=100):Result<List<StoredMemory>> = withContext(Dispatchers.IO){runCatching{
  val base=requireNotNull(prefs.getString("base_url",null));val token=requireNotNull(prefs.getString("token",null))
  val o=request("$base/v1/memories?since=$since&limit=$limit","GET",null,token);val a=o.optJSONArray("items")?:JSONArray()
  (0 until a.length()).map{val x=a.getJSONObject(it);StoredMemory(x.getString("id"),x.getString("kind"),x.getString("text"),x.getLong("createdAt"),x.getLong("updatedAt"),0,if(x.isNull("deletedAt"))null else x.getLong("deletedAt"))}
 }}
 private fun request(url:String,method:String,body:String?,token:String?):JSONObject{require(url.startsWith("https://")){"HTTPS required"};val c=URL(url).openConnection() as HttpURLConnection
  try{c.requestMethod=method;c.connectTimeout=8000;c.readTimeout=12000;c.setRequestProperty("Accept","application/json");if(token!=null)c.setRequestProperty("Authorization","Bearer $token")
   if(body!=null){c.doOutput=true;c.setRequestProperty("Content-Type","application/json; charset=utf-8");c.outputStream.use{it.write(body.toByteArray(Charsets.UTF_8))}}
   val code=c.responseCode;val stream=if(code in 200..299)c.inputStream else c.errorStream;val responseText=stream?.bufferedReader()?.use{it.readText()}.orEmpty();check(code in 200..299){"Cloud HTTP "+code+": "+responseText.substring(0,kotlin.math.min(200,responseText.length))};return JSONObject(responseText)
  }finally{c.disconnect()}
 }
}
