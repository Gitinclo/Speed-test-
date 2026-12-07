package com.example.data.firebase

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

@Keep
@IgnoreExtraProperties
data class CloudPdfEvidenceReport(
    @DocumentId val id: String = "",
    val userId: String = "",
    val reportTitle: String = "",
    val reportCategory: String = "AI_COPILOT_AUDIT",
    val downloadMbps: Double = 0.0,
    val uploadMbps: Double = 0.0,
    val latencyMs: Double = 0.0,
    val healthGrade: String = "A",
    val summaryMarkdown: String = "",
    val integrityHmacHex: String = "",
    val redactedMode: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null
)

interface PdfVaultRepository {
    fun observeUserReports(userId: String): Flow<List<CloudPdfEvidenceReport>>

    suspend fun savePdfReport(
        userId: String,
        reportTitle: String,
        reportCategory: String,
        downloadMbps: Double,
        uploadMbps: Double,
        latencyMs: Double,
        healthGrade: String,
        summaryMarkdown: String,
        integrityHmacHex: String,
        redactedMode: Boolean = true
    ): Result<String>

    suspend fun deletePdfReport(userId: String, reportId: String): Result<Unit>

    suspend fun deleteAllUserReports(userId: String): Result<Int>
}

class FirestorePdfVaultRepository(
    context: Context
) : PdfVaultRepository {

    private val appContext = context.applicationContext

    private val db: FirebaseFirestore? by lazy {
        runCatching {
            val databaseId = appContext.getString(R.string.firestore_database_id)
            FirebaseFirestore.getInstance(databaseId)
        }.getOrNull()
    }

    override fun observeUserReports(userId: String): Flow<List<CloudPdfEvidenceReport>> {
        if (userId.isBlank()) return emptyFlow()
        val firestore = db ?: return emptyFlow()
        val path = "users/$userId/pdf_reports"
        return firestore.collection("users")
            .document(userId)
            .collection("pdf_reports")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .snapshots()
            .map { snapshot ->
                snapshot.documents.mapNotNull { doc ->
                    doc.toObject(
                        CloudPdfEvidenceReport::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
            }
            .catch { throwable ->
                val ex = throwable as? Exception ?: Exception(throwable)
                logFirestoreError(ex, OperationType.LIST, path)
                emit(emptyList())
            }
    }

    override suspend fun savePdfReport(
        userId: String,
        reportTitle: String,
        reportCategory: String,
        downloadMbps: Double,
        uploadMbps: Double,
        latencyMs: Double,
        healthGrade: String,
        summaryMarkdown: String,
        integrityHmacHex: String,
        redactedMode: Boolean
    ): Result<String> {
        val firestore = db
            ?: return Result.failure(IllegalStateException("Firestore database is unavailable"))
        val reportId = "pdf_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val path = "users/$userId/pdf_reports/$reportId"

        val normalizedCategory = if (reportCategory in ALLOWED_CATEGORIES) {
            reportCategory
        } else {
            "AI_COPILOT_AUDIT"
        }
        val normalizedGrade = normalizeGradeForFirestore(healthGrade)
        val safeTitle = reportTitle.trim().ifEmpty { "PulseNet ISP Evidence PDF" }.take(160)
        val safeSummary = summaryMarkdown.trim().ifEmpty { "PulseNet signed SLA evidence summary." }.take(4000)
        val safeHmac = integrityHmacHex.trim().lowercase().let { hex ->
            if (hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' }) {
                hex
            } else {
                hex.padEnd(64, '0').take(64)
            }
        }

        val payload = mapOf(
            "userId" to userId,
            "reportTitle" to safeTitle,
            "reportCategory" to normalizedCategory,
            "downloadMbps" to downloadMbps.coerceIn(0.0, 100000.0),
            "uploadMbps" to uploadMbps.coerceIn(0.0, 100000.0),
            "latencyMs" to latencyMs.coerceIn(0.0, 60000.0),
            "healthGrade" to normalizedGrade,
            "summaryMarkdown" to safeSummary,
            "integrityHmacHex" to safeHmac,
            "redactedMode" to redactedMode,
            "createdAt" to FieldValue.serverTimestamp()
        )

        return try {
            firestore.collection("users")
                .document(userId)
                .collection("pdf_reports")
                .document(reportId)
                .set(payload)
                .await()
            Result.success(reportId)
        } catch (e: Exception) {
            try {
                handleFirestoreError(e, OperationType.CREATE, path)
            } catch (logged: Exception) {
                Result.failure(logged)
            }
        }
    }

    override suspend fun deletePdfReport(userId: String, reportId: String): Result<Unit> {
        val firestore = db
            ?: return Result.failure(IllegalStateException("Firestore database is unavailable"))
        val path = "users/$userId/pdf_reports/$reportId"
        return try {
            firestore.collection("users")
                .document(userId)
                .collection("pdf_reports")
                .document(reportId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            try {
                handleFirestoreError(e, OperationType.DELETE, path)
            } catch (logged: Exception) {
                Result.failure(logged)
            }
        }
    }

    override suspend fun deleteAllUserReports(userId: String): Result<Int> {
        if (userId.isBlank()) return Result.success(0)
        val firestore = db
            ?: return Result.failure(IllegalStateException("Firestore database is unavailable"))
        val path = "users/$userId/pdf_reports"
        return try {
            val snapshot = firestore.collection("users")
                .document(userId)
                .collection("pdf_reports")
                .get()
                .await()
            var deletedCount = 0
            for (doc in snapshot.documents) {
                doc.reference.delete().await()
                deletedCount += 1
            }
            Result.success(deletedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            try {
                handleFirestoreError(e, OperationType.DELETE, path)
            } catch (logged: Exception) {
                Result.failure(logged)
            }
        }
    }

    companion object {
        private val ALLOWED_CATEGORIES = setOf("SINGLE_RUN", "HISTORY_EVIDENCE", "AI_COPILOT_AUDIT")
        private val ALLOWED_GRADES = setOf("A", "B", "C", "D", "F", "N/A")

        fun normalizeGradeForFirestore(rawGrade: String): String {
            val cleaned = rawGrade.trim().uppercase()
            return when {
                cleaned == "A+" || cleaned == "A" -> "A"
                cleaned in ALLOWED_GRADES -> cleaned
                else -> "N/A"
            }
        }
    }
}
