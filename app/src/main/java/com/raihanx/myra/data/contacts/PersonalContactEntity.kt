package com.raihanx.myra.data.contacts

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

/**
 * Persistent private local contact stored in MYRA Personal Contacts.
 * Created by Raihan Sir.
 */
@Entity(
    tableName = "personal_contacts",
    indices = [
        Index(value = ["normalizedPhone"]),
        Index(value = ["name"])
    ]
)
data class PersonalContactEntity(
    @PrimaryKey
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val phoneNumber: String,
    val normalizedPhone: String,
    val aliases: String = "",
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
