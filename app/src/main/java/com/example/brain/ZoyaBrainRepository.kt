package com.example.brain

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ZoyaBrainRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Google Sign-In is required to access Zoya Brain.")
    }

    fun observeMemories(userId: String): Flow<List<BrainMemory>> = flow {
        val currentUid = requireUserId()
        check(currentUid == userId) { "Signed-in user changed; refusing cross-user read." }
        val path = "users/$userId/memories"
        emitAll(
            db.collection("users").document(userId).collection("memories")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        BrainMemory::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun getMemoriesOnce(userId: String): List<BrainMemory> {
        val currentUid = auth.currentUser?.uid?.takeIf { it.isNotBlank() } ?: return emptyList()
        if (currentUid != userId) return emptyList()
        val path = "users/$userId/memories"
        return try {
            val snapshot = db.collection("users").document(userId).collection("memories")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .get()
                .await()
            snapshot.toObjects(
                BrainMemory::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            emptyList()
        }
    }

    suspend fun addMemory(
        userId: String,
        category: BrainCategory,
        content: String,
        source: BrainSource = BrainSource.MANUAL
    ): Result<Unit> {
        var docPath = "users/$userId/memories"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user write." }
            val trimmed = content.trim()
            require(trimmed.isNotEmpty()) { "Please write something for Zoya to remember." }
            require(trimmed.length <= MAX_CONTENT_LENGTH) { "Keep memories under $MAX_CONTENT_LENGTH characters." }

            val docRef = db.collection("users").document(uid).collection("memories").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "category" to category.wireValue,
                "content" to trimmed,
                "source" to source.wireValue,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateMemory(
        userId: String,
        memoryId: String,
        category: BrainCategory,
        content: String,
        source: BrainSource = BrainSource.MANUAL
    ): Result<Unit> {
        var docPath = "users/$userId/memories/$memoryId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user update." }
            require(memoryId.isNotBlank()) { "Memory ID cannot be blank." }
            val trimmed = content.trim()
            require(trimmed.isNotEmpty()) { "Memory content cannot be empty." }
            require(trimmed.length <= MAX_CONTENT_LENGTH) { "Keep memories under $MAX_CONTENT_LENGTH characters." }

            val docRef = db.collection("users").document(uid).collection("memories").document(memoryId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "category" to category.wireValue,
                    "content" to trimmed,
                    "source" to source.wireValue,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteMemory(userId: String, memoryId: String): Result<Unit> {
        var docPath = "users/$userId/memories/$memoryId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing cross-user delete." }
            require(memoryId.isNotBlank()) { "Memory ID cannot be blank." }
            val docRef = db.collection("users").document(uid).collection("memories").document(memoryId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveOrUpdateVoiceMemory(
        category: BrainCategory,
        content: String
    ): Result<String> {
        val uid = auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalStateException("SIGN_IN_REQUIRED"))
        val trimmed = content.trim().take(MAX_CONTENT_LENGTH)
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Memory content cannot be empty."))
        }

        val colRef = db.collection("users").document(uid).collection("memories")
        return try {
            val existing = colRef.get().await().toObjects(
                BrainMemory::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            val normalizedNew = trimmed.lowercase()
            val match = existing.firstOrNull { item ->
                val normalizedExisting = item.content.trim().lowercase()
                normalizedExisting == normalizedNew ||
                    (normalizedExisting.length >= 4 && normalizedNew.contains(normalizedExisting)) ||
                    (normalizedNew.length >= 4 && normalizedExisting.contains(normalizedNew))
            }

            if (match != null && match.id.isNotBlank()) {
                val docRef = colRef.document(match.id)
                docRef.update(
                    mapOf(
                        "category" to category.wireValue,
                        "content" to trimmed,
                        "source" to BrainSource.VOICE.wireValue,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                Result.success("Updated ${category.badgeLabel}: $trimmed")
            } else {
                val docRef = colRef.document()
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "category" to category.wireValue,
                        "content" to trimmed,
                        "source" to BrainSource.VOICE.wireValue,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                Result.success("Saved ${category.badgeLabel}: $trimmed")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, colRef.path)
            Result.failure(e)
        }
    }

    suspend fun removeVoiceMemory(queryText: String): Result<Int> {
        val uid = auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: return Result.failure(IllegalStateException("SIGN_IN_REQUIRED"))
        val normalizedQuery = queryText.trim().lowercase()
        if (normalizedQuery.isEmpty()) {
            return Result.success(0)
        }

        val colRef = db.collection("users").document(uid).collection("memories")
        return try {
            val existing = colRef.get().await().toObjects(
                BrainMemory::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            val targets = existing.filter { item ->
                item.id.isNotBlank() && item.content.trim().lowercase().contains(normalizedQuery)
            }
            for (target in targets) {
                colRef.document(target.id).delete().await()
            }
            Result.success(targets.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, colRef.path)
            Result.failure(e)
        }
    }

    companion object {
        const val MAX_CONTENT_LENGTH = 240
    }
}
