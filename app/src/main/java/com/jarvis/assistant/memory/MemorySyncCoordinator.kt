package com.jarvis.assistant.memory
class MemorySyncCoordinator(private val repository:MemoryRepository,private val cloud:CloudMemoryClient){
 suspend fun sync():Result<SyncReport> = runCatching{
  check(cloud.isPaired()){"Pair this device first"};var uploaded=0
  while(true){val batch=repository.pendingUploads(100);if(batch.isEmpty())break;val accepted=cloud.upload(batch).getOrThrow();check(accepted==batch.size){"Cloud accepted "+accepted+"/"+batch.size};repository.markSynced(batch.map{it.id});uploaded+=accepted;if(batch.size<100)break}
  val remote=cloud.download(0,100).getOrThrow();SyncReport(uploaded,remote.size,remote)
 }
 data class SyncReport(val uploaded:Int,val downloaded:Int,val records:List<StoredMemory>)
}
