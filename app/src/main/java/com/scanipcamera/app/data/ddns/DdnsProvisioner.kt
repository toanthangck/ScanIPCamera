package com.scanipcamera.app.data.ddns

import com.scanipcamera.app.data.scanner.DahuaNetSdkManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Phía máy chủ DDNS mà [DdnsProvisioner] cần (bản thật bọc [CamDdnsSession]). */
interface DdnsBackend {
    suspend fun rootDomains(): List<RootDomain>
    suspend fun myIp(): String?
    suspend fun listSubdomains(): List<Subdomain>
    suspend fun createSubdomain(req: SubdomainCreate): Subdomain
    suspend fun routerConfigs(subdomainId: Int): RouterConfigs
    suspend fun checkPorts(host: String, ports: List<Int>): Map<Int, Boolean>
    suspend fun publicLookup(fqdn: String): LookupResult?
    suspend fun resolveA(host: String): List<String>
    suspend fun updateNotes(id: Int, notes: String)
}

/** Phía đầu ghi mà [DdnsProvisioner] cần (bản thật bọc [DahuaNetSdkManager]). */
interface DvrDdnsPort {
    suspend fun checkLogin(t: DvrTarget): Result<Unit>
    suspend fun getDdnsConfig(t: DvrTarget): Result<List<DahuaDdnsSettings>>
    suspend fun setDdnsConfig(t: DvrTarget, s: DahuaDdnsSettings): Result<Unit>
    suspend fun getNetworkInfo(t: DvrTarget): Result<Pair<DvrNetwork?, UpnpInfo?>>
    suspend fun setDns(t: DvrTarget, dns1: String, dns2: String): Result<Unit>
}

data class DvrTarget(
    val ip: String, val sdkPort: Int, val httpPort: Int, val rtspPort: Int,
    val user: String, val pass: String, val model: String, val serial: String, val mac: String
) {
    override fun toString(): String = "DvrTarget(ip=$ip, sdkPort=$sdkPort, model=$model)"
    val ports: List<Int> get() = listOf(sdkPort, httpPort, rtspPort).filter { it > 0 }.distinct()
}

data class InspectResult(
    val dvrError: String? = null,
    val currentDdns: List<DahuaDdnsSettings> = emptyList(),
    val existing: Subdomain? = null,
    val rootDomains: List<RootDomain> = emptyList(),
    val wanIp: String? = null,
    val backendError: String? = null,
    /** Tình trạng chạy thật của từng mục DDNS đang bật, theo `serverType`. */
    val health: Map<String, DdnsHealth> = emptyMap(),
    val network: DvrNetwork? = null,
    val upnp: UpnpInfo? = null,
    /** Tên miền của tài khoản đang đăng nhập mà từng mục đang trỏ tới (để so khớp tài khoản/mật khẩu DDNS). */
    val ownSubs: Map<String, Subdomain> = emptyMap(),
    /** Tên miền của tài khoản chưa từng nhận IP (tạo trước, chờ gắn vào thiết bị). */
    val waiting: List<Subdomain> = emptyList()
)

data class ProvisionPlan(
    val prefix: String,
    val rootDomainId: Int,
    val customerName: String?,
    val customerPhone: String?,
    val reuse: Subdomain? = null,
    /** Mục DDNS trên đầu ghi sẽ ghi vào: [DdnsProvisioner.DAHUA_TYPE] (mặc định) hoặc [DdnsProvisioner.NOIP_TYPE]. */
    val slot: String = DdnsProvisioner.DAHUA_TYPE,
    /** Chu kỳ cập nhật (phút) ghi vào mục; null = giữ nguyên trên đầu ghi. */
    val keepAliveMin: Int? = null
)

enum class Stage { CREATE, WRITE, WAIT_IP, PORTS }

sealed interface ProvisionStep {
    data object Creating : ProvisionStep
    data class Created(val sub: Subdomain) : ProvisionStep
    data object Writing : ProvisionStep
    data object Written : ProvisionStep
    data class WaitingIp(val elapsedSec: Int) : ProvisionStep
    data class IpOk(val ip: String) : ProvisionStep
    data object IpTimeout : ProvisionStep
    data class PortsChecked(val ports: Map<Int, Boolean>) : ProvisionStep
    data class Failed(val stage: Stage, val message: String, val created: Subdomain?) : ProvisionStep
    data object Done : ProvisionStep
}

class DdnsProvisioner(
    private val backend: DdnsBackend,
    private val dvr: DvrDdnsPort,
    private val pollIntervalMs: Long = 5_000,
    private val pollTimeoutMs: Long = 120_000
) {
    companion object {
        const val DAHUA_TYPE = "Dyndns DDNS"
        /** Đã thử thật 2026-12-09: bộ cập nhật NO-IP của Dahua gửi /nic/update tới máy chủ CameraTuSon và được nhận. */
        const val NOIP_TYPE = "NO-IP DDNS"
        const val DAHUA_PORT = 80
        private const val RELOGIN = "Phiên đăng nhập đã hết hạn, vui lòng đăng nhập lại"
    }

    /** Kiểm tra đăng nhập đầu ghi TRƯỚC khi chạm vào máy chủ (sai mật khẩu thì không tạo gì). */
    suspend fun inspect(t: DvrTarget): InspectResult {
        dvr.checkLogin(t).exceptionOrNull()?.let { return InspectResult(dvrError = it.message ?: "Không đăng nhập được đầu ghi") }
        val current = dvr.getDdnsConfig(t).getOrElse { return InspectResult(dvrError = it.message ?: "Không đọc được DDNS của đầu ghi") }
        val (network, upnp) = dvr.getNetworkInfo(t).getOrNull() ?: (null to null)
        return try {
            val subs = backend.listSubdomains()
            val roots = backend.rootDomains()
            val wan = runCatching { backend.myIp() }.getOrNull()
            InspectResult(
                currentDdns = current,
                existing = subs.firstOrNull { DdnsNaming.noteMatchesDevice(it.notes, t.serial, t.mac) },
                rootDomains = roots,
                wanIp = wan,
                health = healthOf(current, roots.map { it.domain }, wan),
                network = network, upnp = upnp,
                ownSubs = current.mapNotNull { e -> ownSubdomainFor(e, subs)?.let { e.serverType to it } }.toMap(),
                waiting = subs.filter { it.isWaiting }
            )
        } catch (e: DdnsAuthException) {
            InspectResult(currentDdns = current, backendError = RELOGIN, network = network, upnp = upnp)
        } catch (e: Exception) {
            InspectResult(currentDdns = current, backendError = e.message ?: "Lỗi máy chủ DDNS", network = network, upnp = upnp)
        }
    }

    /** Kiểm tra từng mục đang bật: tên miền CameraTuSon hỏi máy chủ, nhà cung cấp khác tra DNS và so với IP WAN. */
    suspend fun healthOf(entries: List<DahuaDdnsSettings>, ownRoots: List<String>, wanIp: String?): Map<String, DdnsHealth> =
        entries.filter { it.enabled && it.domain.isNotBlank() }.associate { e ->
            e.serverType to when (ddnsProvider(e, ownRoots)) {
                DdnsProvider.CAMERATUSON -> cameratusonHealth(e.domain, ownRoots)
                DdnsProvider.DAHUA -> DdnsHealth.Unknown
                else -> dnsHealth(e.domain, wanIp)
            }
        }

    private suspend fun cameratusonHealth(name: String, ownRoots: List<String>): DdnsHealth {
        val candidates = if (name.contains('.')) listOf(name) else (CAMERATUSON_ROOTS + ownRoots).distinct().map { "$name.$it" }
        for (fqdn in candidates) {
            val r = try { backend.publicLookup(fqdn) } catch (e: Exception) { return DdnsHealth.Unknown } ?: continue
            return if (r.status.equals("online", true)) DdnsHealth.Online(r.minutesSinceUpdate) else DdnsHealth.Offline(r.minutesSinceUpdate)
        }
        return DdnsHealth.Unknown
    }

    private suspend fun dnsHealth(host: String, wanIp: String?): DdnsHealth {
        if (wanIp == null || !host.contains('.')) return DdnsHealth.Unknown
        val ips = try { backend.resolveA(host) } catch (e: Exception) { return DdnsHealth.Unknown }
        return when {
            ips.isEmpty() -> DdnsHealth.Unknown
            wanIp in ips -> DdnsHealth.PointsToWan
            else -> DdnsHealth.PointsElsewhere(ips.first())
        }
    }

    fun provision(t: DvrTarget, plan: ProvisionPlan): Flow<ProvisionStep> = flow {
        var sub: Subdomain? = plan.reuse
        var stage = Stage.CREATE
        try {
            if (sub == null) {
                emit(ProvisionStep.Creating)
                val wan = runCatching { backend.myIp() }.getOrNull()
                sub = backend.createSubdomain(
                    SubdomainCreate(
                        subdomainPrefix = plan.prefix,
                        rootDomainId = plan.rootDomainId,
                        initialIp = wan,
                        customerName = plan.customerName?.takeIf { it.isNotBlank() },
                        customerPhone = plan.customerPhone?.takeIf { it.isNotBlank() },
                        deviceModel = t.model.takeIf { it.isNotBlank() },
                        notes = DdnsNaming.buildDeviceNote(t.serial, t.mac),
                        checkPorts = t.ports.joinToString(",").ifEmpty { null }
                    )
                )
            }
            val created = sub!!
            emit(ProvisionStep.Created(created))

            stage = Stage.WRITE
            emit(ProvisionStep.Writing)
            val cfg = backend.routerConfigs(created.id)
            val settings = DahuaDdnsSettings(
                enabled = true, serverType = plan.slot, serverHost = cfg.serverAddress, serverPort = DAHUA_PORT,
                domain = created.fullDomain, username = cfg.username.ifBlank { created.ddnsUsername ?: created.prefix },
                password = cfg.token, keepAliveMin = plan.keepAliveMin
            )
            dvr.setDdnsConfig(t, settings).exceptionOrNull()?.let {
                emit(ProvisionStep.Failed(Stage.WRITE, it.message ?: "Ghi cấu hình DDNS vào đầu ghi thất bại", created)); return@flow
            }
            emit(ProvisionStep.Written)
            // Gắn tên miền tạo trước: ghi số serial/MAC vào ghi chú để lần sau app nhận ra thiết bị (lỗi thì bỏ qua)
            if (plan.reuse != null && !DdnsNaming.noteMatchesDevice(plan.reuse.notes, t.serial, t.mac)) {
                runCatching { backend.updateNotes(created.id, DdnsNaming.buildDeviceNote(t.serial, t.mac)) }
            }

            stage = Stage.WAIT_IP
            val baseline = created.lastUpdatedAt
            var elapsed = 0L
            var okIp: String? = null
            while (elapsed < pollTimeoutMs) {
                emit(ProvisionStep.WaitingIp((elapsed / 1000).toInt()))
                delay(pollIntervalMs)
                elapsed += pollIntervalMs
                val now = try { backend.listSubdomains().firstOrNull { it.id == created.id } } catch (e: DdnsAuthException) { throw e } catch (e: Exception) { null }
                val ip = now?.currentIp
                if (now != null && now.lastUpdatedAt != null && now.lastUpdatedAt != baseline && !ip.isNullOrBlank() && ip != "0.0.0.0") {
                    okIp = ip; break
                }
            }
            emit(if (okIp != null) ProvisionStep.IpOk(okIp) else ProvisionStep.IpTimeout)

            stage = Stage.PORTS
            // Ngay sau khi tạo, DNS (kể cả của máy chủ) có thể còn nhớ 0.0.0.0: kiểm tra bằng IP đầu ghi vừa báo về
            emit(ProvisionStep.PortsChecked(backend.checkPorts(okIp ?: created.fullDomain, t.ports)))
            emit(ProvisionStep.Done)
        } catch (e: DdnsAuthException) {
            emit(ProvisionStep.Failed(stage, RELOGIN, sub))
        } catch (e: Exception) {
            emit(ProvisionStep.Failed(stage, e.message ?: "Lỗi không xác định", sub))
        }
    }
}

/** Bản thật: máy chủ qua [CamDdnsSession]. */
class SessionDdnsBackend(private val session: CamDdnsSession) : DdnsBackend {
    override suspend fun rootDomains() = session.call { rootDomains() }
    override suspend fun myIp() = session.api.myIp()
    override suspend fun listSubdomains() = session.call { listSubdomains() }
    override suspend fun createSubdomain(req: SubdomainCreate) = session.call { createSubdomain(req) }
    override suspend fun routerConfigs(subdomainId: Int) = session.call { routerConfigs(subdomainId) }
    override suspend fun checkPorts(host: String, ports: List<Int>) = session.call { checkPorts(host, ports) }
    override suspend fun publicLookup(fqdn: String) = session.api.publicLookup(fqdn)
    override suspend fun resolveA(host: String) = session.api.resolveA(host)
    override suspend fun updateNotes(id: Int, notes: String) { session.call { updateInfo(id, SubdomainInfoUpdate(notes = notes)) } }
}

/** Bản thật: đầu ghi Dahua qua NetSDK. */
object NetSdkDvrPort : DvrDdnsPort {
    override suspend fun checkLogin(t: DvrTarget) = DahuaNetSdkManager.checkLogin(t.ip, t.sdkPort, t.user, t.pass)
    override suspend fun getDdnsConfig(t: DvrTarget) = DahuaNetSdkManager.getDdnsConfig(t.ip, t.sdkPort, t.user, t.pass)
    override suspend fun setDdnsConfig(t: DvrTarget, s: DahuaDdnsSettings) = DahuaNetSdkManager.setDdnsConfig(t.ip, t.sdkPort, t.user, t.pass, s)
    override suspend fun getNetworkInfo(t: DvrTarget) = DahuaNetSdkManager.getNetworkInfo(t.ip, t.sdkPort, t.user, t.pass)
    override suspend fun setDns(t: DvrTarget, dns1: String, dns2: String) = DahuaNetSdkManager.setDns(t.ip, t.sdkPort, t.user, t.pass, dns1, dns2)
}
