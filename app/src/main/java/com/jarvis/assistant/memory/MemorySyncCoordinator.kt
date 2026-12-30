package com.jarvis.assistant.memory
import android.content.Context
class MemorySyncCoordinator(context:Context,private val repository:MemoryRepository,private val cloud:CloudMemoryClient){
 private val prefs=context.getSharedPreferences("jarvis_cloud_sync",Context.MODE_PRIVATE)
 suspend fun sync():Result<SyncReport> = runCatching{
  check(cloud.isPaired()){"Pair this device first"};var uploaded=0
  while(true){val batch=repository.pendingUploads(100);if(batch.isEmpty())break;val accepted=cloud.upload(batch).getOrThrow();check(accepted==batch.size){"Cloud accepted "+accepted+"/"+batch.size};repository.markSynced(batch.map{it.id});uploaded+=accepted;if(batch.size<100)break}
  var cursor=prefs.getLong("download_cursor",0L);var downloaded=0
  while(true){val remote=cloud.download(cursor,100).getOrThrow();if(remote.isEmpty())break;repository.mergeRemote(remote);downloaded+=remote.size;val next=remote.maxOf{it.updatedAt};if(next<=cursor)break;cursor=next;prefs.edit().putLong("download_cursor",cursor).apply();if(remote.size<100)break}
  SyncReport(uploaded,downloaded)
 }
 data class SyncReport(val uploaded:Int,val downloaded:Int)
}
