package com.scanipcamera.app.data.ddns

import com.google.gson.annotations.SerializedName

data class DdnsUser(
    val id: Int = 0,
    val username: String = "",
    val email: String = "",
    @SerializedName("full_name") val fullName: String? = null,
    val role: String = "user"
)

sealed interface LoginOutcome {
    data class Success(val token: String, val user: DdnsUser) : LoginOutcome
    data class NeedTwoFa(val ticket: String) : LoginOutcome
}

data class RootDomain(
    val id: Int,
    val domain: String,
    @SerializedName("is_primary") val isPrimary: Boolean = false,
    @SerializedName("owner_user_id") val ownerUserId: Int? = null
) {
    /** Tên miền thương hiệu riêng của người dùng (không phải tên miền hệ thống). */
    val isBrand: Boolean get() = ownerUserId != null
}

data class Subdomain(
    val id: Int,
    @SerializedName("subdomain_prefix") val prefix: String,
    @SerializedName("full_domain") val fullDomain: String,
    @SerializedName("current_ip") val currentIp: String? = null,
    val status: String = "",
    @SerializedName("ddns_username") val ddnsUsername: String? = null,
    @SerializedName("ddns_password") val ddnsPassword: String? = null,
    val notes: String? = null,
    @SerializedName("last_updated_at") val lastUpdatedAt: String? = null
) {
    override fun toString(): String = "Subdomain(id=$id, fullDomain=$fullDomain, currentIp=$currentIp, status=$status)"
}

data class SubdomainCreate(
    @SerializedName("subdomain_prefix") val subdomainPrefix: String,
    @SerializedName("root_domain_id") val rootDomainId: Int,
    @SerializedName("initial_ip") val initialIp: String? = null,
    @SerializedName("customer_name") val customerName: String? = null,
    @SerializedName("customer_phone") val customerPhone: String? = null,
    @SerializedName("device_model") val deviceModel: String? = null,
    val notes: String? = null,
    @SerializedName("check_ports") val checkPorts: String? = null
)

data class RouterConfigs(
    @SerializedName("full_domain") val fullDomain: String,
    @SerializedName("subdomain_prefix") val prefix: String,
    val hostname: String,
    val token: String,
    @SerializedName("server_address") val serverAddress: String,
    val username: String = ""
) {
    constructor(fullDomain: String, prefix: String, username: String, token: String, serverAddress: String) :
        this(fullDomain, prefix, prefix, token, serverAddress, username)
    override fun toString(): String = "RouterConfigs(fullDomain=$fullDomain, username=$username, serverAddress=$serverAddress)"
}

/** Phiên đăng nhập hết hạn hoặc không hợp lệ (HTTP 401 trên API cần đăng nhập). */
class DdnsAuthException(message: String = "Phiên đăng nhập đã hết hạn, vui lòng đăng nhập lại") : Exception(message)

/** Lỗi từ máy chủ DDNS; [message] là `detail` tiếng Việt do máy chủ trả về. */
class DdnsApiException(val httpCode: Int, message: String) : Exception(message)

/** Gói tài khoản hiện tại, từ `GET /api/user/account` (tên và màu gói do admin cấu hình trên máy chủ). */
data class AccountInfo(
    val tier: String,
    val tierName: String,
    val badgeColor: String?,
    val status: String,
    val expiresAt: String?,
    val daysLeft: Int?,
    val used: Int,
    val hostnameLimit: Int?
)
