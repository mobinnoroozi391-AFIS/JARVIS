package com.jarvis.assistant.memory
import android.content.Context
import kotlinx.coroutines.flow.Flow
import java.util.UUID
class MemoryRepository(context:Context){
 private val dao=MemoryDatabase.get(context).memoryDao()
 suspend fun remember(text:String,kind:MemoryKind=MemoryKind.LONG_TERM):String?{val clean=text.trim();if(clean.isEmpty())return null;val now=System.currentTimeMillis();val id=UUID.randomUUID().toString();dao.upsert(StoredMemory(id,kind.name,clean,now,now,1));return id}
 fun observeRecent(limit:Int=100):Flow<List<StoredMemory>> = dao.observeRecent(limit)
 suspend fun search(kind:MemoryKind?=null,limit:Int=100)=dao.find(kind?.name,limit.coerceIn(1,500))
 suspend fun pendingUploads(limit:Int=100)=dao.pending(limit.coerceIn(1,100))
 suspend fun markSynced(ids:List<String>){if(ids.isNotEmpty())dao.markSynced(ids)}
 suspend fun mergeRemote(items:List<StoredMemory>){
  for(remote in items){
   val local=dao.getById(remote.id)
   if(local==null || (local.syncState==0 && remote.updatedAt>local.updatedAt)) dao.upsert(remote.copy(syncState=0))
  }
 }
 suspend fun count()=dao.count()
}
