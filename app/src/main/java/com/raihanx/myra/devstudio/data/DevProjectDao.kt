package com.raihanx.myra.devstudio.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface DevProjectDao {

    @Query("SELECT * FROM dev_projects ORDER BY updatedAt DESC")
    fun observeAllProjects(): Flow<List<DevProjectEntity>>

    @Query("SELECT * FROM dev_projects ORDER BY updatedAt DESC")
    suspend fun getAllProjects(): List<DevProjectEntity>

    @Query("SELECT * FROM dev_projects WHERE id = :id LIMIT 1")
    suspend fun getProjectById(id: String): DevProjectEntity?

    @Query("SELECT * FROM dev_projects WHERE LOWER(name) LIKE '%' || LOWER(:query) || '%' ORDER BY updatedAt DESC LIMIT 1")
    suspend fun findBestMatchingProject(query: String): DevProjectEntity?

    @Query("SELECT * FROM dev_projects ORDER BY updatedAt DESC LIMIT 1")
    suspend fun getMostRecentProject(): DevProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProject(project: DevProjectEntity)

    @Delete
    suspend fun deleteProject(project: DevProjectEntity)
}
