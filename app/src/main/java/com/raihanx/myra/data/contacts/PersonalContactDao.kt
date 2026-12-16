package com.raihanx.myra.data.contacts

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PersonalContactDao {

    @Query("SELECT * FROM personal_contacts ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<PersonalContactEntity>>

    @Query("SELECT * FROM personal_contacts ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAll(): List<PersonalContactEntity>

    @Query("SELECT * FROM personal_contacts WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PersonalContactEntity?

    @Query("SELECT * FROM personal_contacts WHERE normalizedPhone = :normalizedPhone LIMIT 1")
    suspend fun findByNormalizedPhone(normalizedPhone: String): PersonalContactEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(contact: PersonalContactEntity)

    @Query("DELETE FROM personal_contacts WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT COUNT(*) FROM personal_contacts")
    suspend fun count(): Int
}
