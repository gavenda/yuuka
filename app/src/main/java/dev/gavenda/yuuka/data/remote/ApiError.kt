package dev.gavenda.yuuka.data.remote

import com.google.firebase.firestore.FirebaseFirestoreException
import java.io.IOException

/** An error carrying an HTTP-like status code and optional per-field details. */
class ApiError(
    val status: Int,
    message: String,
    val details: Map<String, List<String>>? = null,
) : Exception(message)

/** Runs a Firestore or network suspend call, translating failures into an [ApiError]. */
suspend fun <T> apiCall(block: suspend () -> T): T {
    return try {
        block()
    } catch (e: ApiError) {
        throw e
    } catch (e: FirebaseFirestoreException) {
        val status = when (e.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED -> 403
            FirebaseFirestoreException.Code.UNAUTHENTICATED -> 401
            FirebaseFirestoreException.Code.NOT_FOUND -> 404
            FirebaseFirestoreException.Code.ALREADY_EXISTS -> 409
            FirebaseFirestoreException.Code.UNAVAILABLE -> 0
            else -> 500
        }
        throw ApiError(status, e.message ?: "Sync failed.", null)
    } catch (_: IOException) {
        throw ApiError(0, "Network error. Check your connection.", null)
    }
}
