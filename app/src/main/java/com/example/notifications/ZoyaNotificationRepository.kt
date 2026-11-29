package com.example.notifications

import android.content.Context
import com.example.R
import com.example.brain.OperationType
import com.example.brain.handleFirestoreError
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class ZoyaNotificationRepository(
    dbProvider: () -> FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private val db: FirebaseFirestore by lazy(LazyThreadSafetyMode.SYNCHRONIZED, dbProvider)

    constructor(context: Context) : this(
        dbProvider = {
            FirebaseFirestore.getInstance(
                context.applicationContext.getString(R.string.firestore_database_id)
            )
        }
    )

    fun observeAnnouncements(): Flow<List<ZoyaAnnouncement>> = flow {
        val currentUser = auth.currentUser
        if (currentUser == null || currentUser.uid.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = COLLECTION_ANNOUNCEMENTS
        emitAll(
            db.collection(COLLECTION_ANNOUNCEMENTS)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(MAX_FETCH_LIMIT)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ZoyaAnnouncement::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser != null) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }.flowOn(Dispatchers.IO)

    suspend fun fetchLatestAnnouncementsOnce(): List<ZoyaAnnouncement> {
        val currentUser = auth.currentUser
        if (currentUser == null || currentUser.uid.isBlank()) return emptyList()
        return try {
            val snapshot = db.collection(COLLECTION_ANNOUNCEMENTS)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(MAX_FETCH_LIMIT)
                .get()
                .await()
            snapshot.toObjects(
                ZoyaAnnouncement::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, COLLECTION_ANNOUNCEMENTS)
            emptyList()
        }
    }

    suspend fun publishAnnouncement(
        title: String,
        message: String,
        category: AnnouncementCategory
    ): Result<Unit> {
        var docPath = COLLECTION_ANNOUNCEMENTS
        return try {
            val user = auth.currentUser
                ?: return Result.failure(IllegalStateException("Google Sign-In required."))
            val uid = user.uid.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("Invalid user session."))
            val email = user.email?.trim().orEmpty()
            require(isAdminEmail(email)) { "Only Jaber Sir (Admin) can broadcast updates." }

            val cleanTitle = title.trim()
            val cleanMessage = message.trim()
            require(cleanTitle.isNotEmpty() && cleanTitle.length <= MAX_TITLE_LENGTH) {
                "Title 1 to $MAX_TITLE_LENGTH characters er moddhe dao."
            }
            require(cleanMessage.isNotEmpty() && cleanMessage.length <= MAX_MESSAGE_LENGTH) {
                "Message 1 to $MAX_MESSAGE_LENGTH characters er moddhe dao."
            }

            val docRef = db.collection(COLLECTION_ANNOUNCEMENTS).document()
            docPath = docRef.path
            val payload = mapOf(
                "title" to cleanTitle,
                "message" to cleanMessage,
                "category" to category.wireValue,
                "authorUid" to uid,
                "authorEmail" to email,
                "createdAt" to FieldValue.serverTimestamp()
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

    suspend fun deleteAnnouncement(announcementId: String): Result<Unit> {
        val docPath = "$COLLECTION_ANNOUNCEMENTS/$announcementId"
        return try {
            val user = auth.currentUser
                ?: return Result.failure(IllegalStateException("Google Sign-In required."))
            require(isAdminEmail(user.email)) { "Only admin can delete announcements." }
            require(announcementId.isNotBlank()) { "Invalid announcement ID." }
            db.collection(COLLECTION_ANNOUNCEMENTS).document(announcementId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    companion object {
        const val COLLECTION_ANNOUNCEMENTS = "announcements"
        const val ADMIN_EMAIL = "jabervai1013@gmail.com"
        const val MAX_TITLE_LENGTH = 100
        const val MAX_MESSAGE_LENGTH = 500
        private const val MAX_FETCH_LIMIT = 30L

        fun isAdminEmail(email: String?): Boolean {
            return email?.trim()?.equals(ADMIN_EMAIL, ignoreCase = true) == true
        }
    }
}
