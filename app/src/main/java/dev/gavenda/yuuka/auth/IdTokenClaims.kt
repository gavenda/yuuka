package dev.gavenda.yuuka.auth

import com.google.firebase.auth.FirebaseUser

/** Profile claims shown in the navigation rail and drawer header. */
data class IdTokenClaims(
    val name: String? = null,
    val email: String? = null,
    val picture: String? = null,
)

fun FirebaseUser.toClaims(): IdTokenClaims = IdTokenClaims(
    name = displayName,
    email = email,
    picture = photoUrl?.toString(),
)
