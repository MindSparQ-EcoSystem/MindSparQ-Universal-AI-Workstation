package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface MindSparqDao {

    // Providers
    @Query("SELECT * FROM providers ORDER BY createdAt ASC")
    fun observeProviders(): Flow<List<ProviderEntity>>

    @Query("SELECT * FROM providers WHERE id = :id LIMIT 1")
    suspend fun getProviderById(id: String): ProviderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProvider(provider: ProviderEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertProvidersIfMissing(providers: List<ProviderEntity>)

    // Catalog Models
    @Query("SELECT * FROM models ORDER BY providerId ASC, displayName ASC")
    fun observeCatalogModels(): Flow<List<CatalogModelEntity>>

    @Query("SELECT * FROM models WHERE id = :id LIMIT 1")
    suspend fun getCatalogModelById(id: String): CatalogModelEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCatalogModels(models: List<CatalogModelEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCatalogModel(model: CatalogModelEntity)

    @Query("DELETE FROM models WHERE providerId = :providerId")
    suspend fun deleteModelsByProvider(providerId: String)

    // Local Models
    @Query("SELECT * FROM local_models ORDER BY importedAt DESC")
    fun observeLocalModels(): Flow<List<LocalModelEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLocalModel(model: LocalModelEntity)

    @Query("DELETE FROM local_models WHERE id = :id")
    suspend fun deleteLocalModel(id: String)

    @Query("UPDATE local_models SET loadStatus = :status WHERE id = :id")
    suspend fun updateLocalModelStatus(id: String, status: String)

    @Query("UPDATE local_models SET loadStatus = 'READY' WHERE loadStatus = 'LOADED'")
    suspend fun clearAllLoadedLocalModels()

    // Downloads
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeDownloads(): Flow<List<DownloadEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownload(download: DownloadEntity)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteDownload(id: String)

    // Conversations & Messages
    @Query("SELECT * FROM conversations ORDER BY pinned DESC, updatedAt DESC")
    fun observeConversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    suspend fun getConversationById(id: String): ConversationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertConversation(conversation: ConversationEntity)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: String)

    @Query("UPDATE conversations SET title = :title, updatedAt = :updatedAt WHERE id = :id")
    suspend fun renameConversation(id: String, title: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE conversations SET pinned = :pinned WHERE id = :id")
    suspend fun setConversationPinned(id: String, pinned: Boolean)

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    fun observeMessages(conversationId: String): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :conversationId ORDER BY createdAt ASC")
    suspend fun getMessagesSnapshot(conversationId: String): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessage(message: MessageEntity)

    @Query("DELETE FROM messages WHERE id = :messageId")
    suspend fun deleteMessage(messageId: String)

    // Agents
    @Query("SELECT * FROM agents ORDER BY name ASC")
    fun observeAgents(): Flow<List<AgentEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAgentsIfMissing(agents: List<AgentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAgent(agent: AgentEntity)

    // Workflow Runs
    @Query("SELECT * FROM workflow_runs ORDER BY startedAt DESC")
    fun observeWorkflowRuns(): Flow<List<WorkflowRunEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWorkflowRun(run: WorkflowRunEntity)

    @Query("DELETE FROM workflow_runs WHERE id = :id")
    suspend fun deleteWorkflowRun(id: String)

    // Memory Items
    @Query("SELECT * FROM memory_items ORDER BY pinned DESC, createdAt DESC")
    fun observeMemoryItems(): Flow<List<MemoryItemEntity>>

    @Query("SELECT * FROM memory_items ORDER BY pinned DESC, relevanceScore DESC, createdAt DESC")
    suspend fun getAllMemoryItemsSnapshot(): List<MemoryItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemoryItem(item: MemoryItemEntity)

    @Query("DELETE FROM memory_items WHERE id = :id")
    suspend fun deleteMemoryItem(id: String)

    // Benchmarks
    @Query("SELECT * FROM benchmark_results ORDER BY testTimestamp DESC")
    fun observeBenchmarkResults(): Flow<List<BenchmarkResultEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBenchmarkResult(result: BenchmarkResultEntity)

    // MCP & Skills
    @Query("SELECT * FROM mcp_servers ORDER BY name ASC")
    fun observeMcpServers(): Flow<List<McpServerEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMcpServer(server: McpServerEntity)

    @Query("DELETE FROM mcp_servers WHERE id = :id")
    suspend fun deleteMcpServer(id: String)

    @Query("SELECT * FROM skills ORDER BY name ASC")
    fun observeSkills(): Flow<List<SkillEntity>>

    @Query("SELECT * FROM skills WHERE enabled = 1 ORDER BY scope ASC, name ASC")
    suspend fun getEnabledSkillsSnapshot(): List<SkillEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSkillsIfMissing(skills: List<SkillEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSkill(skill: SkillEntity)

    @Query("DELETE FROM skills WHERE id = :id")
    suspend fun deleteSkill(id: String)
}
