package com.backrooms.vhs.auth

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.backrooms.vhs.network.AuthSessionResponse
import com.backrooms.vhs.network.ServerPlayerState
import com.backrooms.vhs.network.WorldSyncClient
import com.example.BuildConfig
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Estado observable de la cuenta del jugador (Invitado o Vinculada con Google).
 */
data class AccountSession(
    val userId: String = "",
    val token: String = "",
    val displayName: String = "Invitado",
    val isLinked: Boolean = false,
    val isBusy: Boolean = false,
    val isRemoteBackend: Boolean = false,
    val statusNote: String? = null
) {
    val badgeText: String
        get() = if (isLinked) "VINCULADO: $displayName" else "INVITADO"
}

/**
 * Gestiona la entrada sin fricción como Invitado (POST /auth/guest) y la vinculación
 * con Google Sign-In mediante Android Credential Manager (POST /auth/link-google).
 * El token de sesión se guarda en almacenamiento privado de la app y nunca se escribe en logs.
 */
class AuthManager(
    context: Context,
    private val syncClient: WorldSyncClient
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _session = MutableStateFlow(loadStoredSession())
    val session: StateFlow<AccountSession> = _session.asStateFlow()

    private fun loadStoredSession(): AccountSession {
        return AccountSession(
            userId = prefs.getString(KEY_USER_ID, "").orEmpty(),
            token = prefs.getString(KEY_TOKEN, "").orEmpty(),
            displayName = prefs.getString(KEY_DISPLAY_NAME, "Invitado").orEmpty().ifBlank { "Invitado" },
            isLinked = prefs.getBoolean(KEY_IS_LINKED, false),
            isRemoteBackend = syncClient.isRemoteConfigured
        )
    }

    private fun persistSession(userId: String, token: String, displayName: String, isLinked: Boolean) {
        prefs.edit()
            .putString(KEY_USER_ID, userId)
            .putString(KEY_TOKEN, token)
            .putString(KEY_DISPLAY_NAME, displayName)
            .putBoolean(KEY_IS_LINKED, isLinked)
            .apply()
        _session.value = AccountSession(
            userId = userId,
            token = token,
            displayName = displayName,
            isLinked = isLinked,
            isBusy = false,
            isRemoteBackend = syncClient.isRemoteConfigured
        )
    }

    /**
     * Garantiza una sesión activa sin pedir registro ni contraseñas al entrar en modo Online.
     */
    suspend fun ensureGuestSession(preferredName: String = ""): Result<AccountSession> {
        val current = _session.value
        val isLocalPoisoned = syncClient.isRemoteConfigured && current.token == "local-guest-token"
        if (!isLocalPoisoned && current.token.isNotBlank() && current.userId.isNotBlank()) {
            return Result.success(current)
        }
        if (isLocalPoisoned) {
            clearSession()
        }
        _session.value = _session.value.copy(isBusy = true, statusNote = null)
        val result = syncClient.createGuestSession(preferredName)
        return result.fold(
            onSuccess = { auth ->
                persistSession(auth.userId, auth.token, auth.displayName, auth.isLinked)
                Result.success(_session.value)
            },
            onFailure = { err ->
                _session.value = _session.value.copy(isBusy = false, statusNote = err.message)
                Result.failure(err)
            }
        )
    }

    fun setBusy(busy: Boolean, statusNote: String? = _session.value.statusNote) {
        _session.value = _session.value.copy(isBusy = busy, statusNote = statusNote)
    }

    fun clearSession() {
        prefs.edit()
            .remove(KEY_USER_ID)
            .remove(KEY_TOKEN)
            .remove(KEY_DISPLAY_NAME)
            .remove(KEY_IS_LINKED)
            .apply()
        _session.value = AccountSession(isRemoteBackend = syncClient.isRemoteConfigured)
    }

    /**
     * Cierra la sesión de Google vinculada, limpia el estado de Credential Manager
     * y deja la app lista para iniciar con otra cuenta o como invitado.
     */
    suspend fun signOutGoogle(activityContext: Context) {
        try {
            val credentialManager = CredentialManager.create(activityContext)
            credentialManager.clearCredentialState(ClearCredentialStateRequest())
        } catch (_: Throwable) {
            // Ignorar si Credential Manager no tiene credenciales cacheadas
        }
        clearSession()
        _session.value = _session.value.copy(
            isBusy = false,
            statusNote = "Sesión de Google cerrada"
        )
    }

    /**
     * Abre Android Credential Manager para obtener un idToken de Google y lo envía al Worker
     * (`POST /auth/link-google`) para vincular la cuenta actual o recuperar progreso existente.
     */
    suspend fun linkWithGoogle(activityContext: Context): Result<AuthSessionResponse> {
        val webClientId = BuildConfig.GOOGLE_WEB_CLIENT_ID.trim()
        if (webClientId.isEmpty() || webClientId.equals("UNCONFIGURED", ignoreCase = true)) {
            val msg = "Configura GOOGLE_WEB_CLIENT_ID en Secrets (.env) para vincular con Google."
            _session.value = _session.value.copy(isBusy = false, statusNote = msg)
            return Result.failure(IllegalStateException(msg))
        }
        if (!syncClient.isRemoteConfigured) {
            val msg = "Configura CLOUDFLARE_WORKER_URL en Secrets (.env) para vincular tu cuenta."
            _session.value = _session.value.copy(isBusy = false, statusNote = msg)
            return Result.failure(IllegalStateException(msg))
        }

        val active = ensureGuestSession().getOrElse {
            return Result.failure(it)
        }

        _session.value = _session.value.copy(isBusy = true, statusNote = "Conectando con Google...")
        return try {
            val credentialManager = CredentialManager.create(activityContext)
            val googleOption = GetSignInWithGoogleOption.Builder(webClientId).build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleOption)
                .build()
            val result = credentialManager.getCredential(
                request = request,
                context = activityContext
            )
            val googleCred = GoogleIdTokenCredential.createFrom(result.credential.data)
            val idToken = googleCred.idToken

            val linkRes = syncClient.linkGoogleAccount(active.token, idToken)
            linkRes.fold(
                onSuccess = { auth ->
                    persistSession(auth.userId, auth.token, auth.displayName, true)
                    Result.success(auth)
                },
                onFailure = { err ->
                    _session.value = _session.value.copy(isBusy = false, statusNote = err.message)
                    Result.failure(err)
                }
            )
        } catch (_: GetCredentialCancellationException) {
            _session.value = _session.value.copy(isBusy = false, statusNote = "Vinculación cancelada")
            Result.failure(Exception("Vinculación cancelada"))
        } catch (e: GetCredentialException) {
            val msg = "Google Sign-In no disponible en este dispositivo"
            _session.value = _session.value.copy(isBusy = false, statusNote = msg)
            Result.failure(Exception(msg, e))
        } catch (e: Exception) {
            val msg = e.message ?: "No se pudo vincular la cuenta de Google"
            _session.value = _session.value.copy(isBusy = false, statusNote = msg)
            Result.failure(e)
        }
    }

    /**
     * Descarga el estado de inventario y posición desde la nube para sesiones Online.
     */
    suspend fun fetchCloudState(): Result<ServerPlayerState> {
        val active = ensureGuestSession().getOrElse { return Result.failure(it) }
        val res = syncClient.fetchMyState(active.token)
        if (res.isFailure) {
            val msg = res.exceptionOrNull()?.message.orEmpty()
            // Si la sesión local de invitado expiró o fue rechazada, reintentar creando una nueva
            if (!active.isLinked && (msg.contains("401") || msg.contains("404") || msg.contains("Sesión") || msg.contains("no encontrado"))) {
                clearSession()
                val renewed = ensureGuestSession().getOrElse { return Result.failure(it) }
                return syncClient.fetchMyState(renewed.token)
            }
        }
        return res
    }

    fun clearStatusNote() {
        if (_session.value.statusNote != null) {
            _session.value = _session.value.copy(statusNote = null)
        }
    }

    companion object {
        private const val PREFS_NAME = "backrooms_vhs_auth_v1"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_TOKEN = "session_token"
        private const val KEY_DISPLAY_NAME = "display_name"
        private const val KEY_IS_LINKED = "is_linked"
    }
}
