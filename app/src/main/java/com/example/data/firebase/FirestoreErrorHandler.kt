package com.example.data.firebase

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write")
}

fun buildFirestoreErrorJson(
    exception: Exception,
    operationType: OperationType,
    path: String?
): String {
    val currentUser = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()

    val providerInfoArray = JSONArray()
    currentUser?.providerData?.forEach { profile ->
        val providerObj = JSONObject().apply {
            put("providerId", profile.providerId)
            put("displayName", profile.displayName ?: JSONObject.NULL)
            put("email", profile.email ?: JSONObject.NULL)
            put("photoUrl", profile.photoUrl?.toString() ?: JSONObject.NULL)
        }
        providerInfoArray.put(providerObj)
    }

    val authInfo = JSONObject().apply {
        put("userId", currentUser?.uid ?: JSONObject.NULL)
        put("email", currentUser?.email ?: JSONObject.NULL)
        put("emailVerified", currentUser?.isEmailVerified ?: JSONObject.NULL)
        put("isAnonymous", currentUser?.isAnonymous ?: JSONObject.NULL)
        put("tenantId", currentUser?.tenantId ?: JSONObject.NULL)
        put("providerInfo", providerInfoArray)
    }

    val errorObj = JSONObject().apply {
        put("error", exception.message ?: exception.toString())
        put("operationType", operationType.value)
        put("path", path ?: JSONObject.NULL)
        put("authInfo", authInfo)
    }

    return errorObj.toString()
}

fun logFirestoreError(
    exception: Exception,
    operationType: OperationType,
    path: String?
): String {
    val jsonString = buildFirestoreErrorJson(exception, operationType, path)
    Log.e("FirestoreError", jsonString, exception)
    return jsonString
}

fun handleFirestoreError(
    exception: Exception,
    operationType: OperationType,
    path: String?
): Nothing {
    val jsonString = logFirestoreError(exception, operationType, path)
    throw RuntimeException(jsonString, exception)
}
