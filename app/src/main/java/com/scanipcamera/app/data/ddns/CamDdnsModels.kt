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
    @SerializedName("last_updated_at") val lastUpdatedAt: String? = null,
    // --- Thêm cho màn hình quản lý tên miền ---
    @SerializedName("health_status") val healthStatus: String? = null,
    @SerializedName("health_message") val healthMessage: String? = null,
    @SerializedName("customer_name") val customerName: String? = null,
    @SerializedName("customer_phone") val customerPhone: String? = null,
    @SerializedName("customer_email") val customerEmail: String? = null,
    @SerializedName("device_model") val deviceModel: String? = null,
    @SerializedName("check_ports") val checkPorts: String? = null,
    @SerializedName("created_at") val createdAt: String? = null,
    @SerializedName("previous_ip") val previousIp: String? = null,
    @SerializedName("ip_changed_at") val ipChangedAt: String? = null,
    @SerializedName("notify_owner_email") val notifyOwnerEmail: Boolean = true,
    @SerializedName("notify_owner_tg") val notifyOwnerTg: Boolean = true,
    @SerializedName("notify_cust_email") val notifyCustEmail: Boolean = true,
    @SerializedName("notify_cust_tg") val notifyCustTg: Boolean = true,
    @SerializedName("customer_expires_at") val customerExpiresAt: String? = null,
    @SerializedName("customer_expiry_status") val customerExpiryStatus: String? = null,
    @SerializedName("customer_days_left") val customerDaysLeft: Int? = null,
    @SerializedName("expires_at") val planExpiresAt: String? = null,
    @SerializedName("root_domain") val rootDomain: RootDomain? = null
) {
    /** Tên miền chưa từng nhận IP từ thiết bị (máy chủ báo `waiting`): có thể gắn vào thiết bị. */
    val isWaiting: Boolean get() = healthStatus == "waiting"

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

/** Body `PUT /api/user/subdomain/{id}/info`: trường null không gửi (giữ nguyên trên máy chủ). */
data class SubdomainInfoUpdate(
    @SerializedName("customer_name") val customerName: String? = null,
    @SerializedName("customer_phone") val customerPhone: String? = null,
    @SerializedName("device_model") val deviceModel: String? = null,
    val notes: String? = null,
    @SerializedName("check_ports") val checkPorts: String? = null,
    @SerializedName("customer_email") val customerEmail: String? = null,
    @SerializedName("notify_owner_email") val notifyOwnerEmail: Boolean? = null,
    @SerializedName("notify_owner_tg") val notifyOwnerTg: Boolean? = null,
    @SerializedName("notify_cust_email") val notifyCustEmail: Boolean? = null,
    @SerializedName("notify_cust_tg") val notifyCustTg: Boolean? = null
)

data class OutagePeriod(val start: String?, val end: String?, val ongoing: Boolean = false, val duration: String? = null)
data class OutageLongest(val duration: String?, val start: String?)
data class OutageSummary(
    val tracked: Boolean = true,
    val days: Int = 7,
    val count: Int = 0,
    val total: String? = null,
    val longest: OutageLongest? = null,
    val items: List<OutagePeriod> = emptyList(),
    val message: String? = null
)

/** Một mục "Gần đây": kind = ongoing | outage | ip. */
data class RecentEvent(
    val kind: String, val start: String? = null, val end: String? = null, val duration: String? = null,
    val at: String? = null, val old: String? = null, val new: String? = null
)

data class IpLogEntry(
    val id: Int = 0,
    @SerializedName("subdomain_id") val subdomainId: Int? = null,
    @SerializedName("old_ip") val oldIp: String? = null,
    @SerializedName("new_ip") val newIp: String? = null,
    @SerializedName("client_ip") val clientIp: String? = null,
    @SerializedName("user_agent") val userAgent: String? = null,
    val status: String = "",
    val message: String? = null,
    @SerializedName("created_at") val createdAt: String? = null
)

data class ExpiryHistoryEntry(val at: String?, val by: String?, val detail: String?)
