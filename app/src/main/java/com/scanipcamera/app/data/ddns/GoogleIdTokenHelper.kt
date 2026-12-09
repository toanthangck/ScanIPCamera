package com.scanipcamera.app.data.ddns

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/** Lấy Google ID token (aud = client web của máy chủ DDNS) qua Credential Manager. */
object GoogleIdTokenHelper {
    const val SERVER_CLIENT_ID = "756419043785-fn4g9oabkq4vsm8514q162ldjuur1pus.apps.googleusercontent.com"

    suspend fun getIdToken(activity: Activity): Result<String> {
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(SERVER_CLIENT_ID)
            .setAutoSelectEnabled(false)
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        return try {
            val cred = CredentialManager.create(activity).getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                Result.success(GoogleIdTokenCredential.createFrom(cred.data).idToken)
            } else Result.failure(Exception("Không nhận được thông tin đăng nhập Google"))
        } catch (e: GetCredentialCancellationException) {
            Result.failure(Exception("Đã huỷ đăng nhập Google"))
        } catch (e: NoCredentialException) {
            Result.failure(Exception("Không có tài khoản Google trên máy, hoặc app chưa được khai báo với Google (OAuth client Android)"))
        } catch (e: GetCredentialException) {
            Result.failure(Exception("Đăng nhập Google thất bại: ${e.message ?: e.type}"))
        }
    }
}
