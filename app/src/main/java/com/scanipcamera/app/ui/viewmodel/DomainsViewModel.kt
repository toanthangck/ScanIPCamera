package com.scanipcamera.app.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.scanipcamera.app.ScanCamApp
import com.scanipcamera.app.data.ddns.DdnsAuthException
import com.scanipcamera.app.data.ddns.ExpiryHistoryEntry
import com.scanipcamera.app.data.ddns.IpLogEntry
import com.scanipcamera.app.data.ddns.OutageSummary
import com.scanipcamera.app.data.ddns.RecentEvent
import com.scanipcamera.app.data.ddns.RootDomain
import com.scanipcamera.app.data.ddns.Subdomain
import com.scanipcamera.app.data.ddns.SubdomainCreate
import com.scanipcamera.app.data.ddns.SubdomainInfoUpdate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Nhật ký của một tên miền (tải khi mở chi tiết). */
data class DomainDetail(
    val outages7: OutageSummary? = null,
    val outages30: OutageSummary? = null,
    val recent: List<RecentEvent> = emptyList(),
    val logs: List<IpLogEntry> = emptyList(),
    val history: List<ExpiryHistoryEntry> = emptyList(),
    val loading: Boolean = false
)

/** Màn hình "Tên miền của tôi": danh sách, chi tiết, sửa thông tin, hạn khách, thông báo, nhật ký. */
class DomainsViewModel(app: Application) : AndroidViewModel(app) {
    private val session get() = (getApplication<Application>() as ScanCamApp).ddnsSession

    private val _domains = MutableStateFlow<List<Subdomain>>(emptyList())
    val domains: StateFlow<List<Subdomain>> = _domains.asStateFlow()
    private val _roots = MutableStateFlow<List<RootDomain>>(emptyList())
    val roots: StateFlow<List<RootDomain>> = _roots.asStateFlow()
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()
    private val _selectedId = MutableStateFlow<Int?>(null)
    val selectedId: StateFlow<Int?> = _selectedId.asStateFlow()
    private val _detail = MutableStateFlow(DomainDetail())
    val detail: StateFlow<DomainDetail> = _detail.asStateFlow()

    fun clearMessage() { _message.value = null }

    private fun errorText(e: Throwable) = if (e is DdnsAuthException) "Phiên đăng nhập đã hết hạn, hãy đăng nhập lại" else e.message ?: "Lỗi máy chủ DDNS"

    fun refresh() {
        viewModelScope.launch {
            _loading.value = true
            try {
                _domains.value = session.call { listSubdomains() }
                if (_roots.value.isEmpty()) _roots.value = runCatching { session.call { rootDomains() } }.getOrDefault(emptyList())
            } catch (e: Exception) {
                _message.value = errorText(e)
            } finally { _loading.value = false }
        }
    }

    fun select(id: Int?) {
        _selectedId.value = id
        _detail.value = DomainDetail()
        if (id != null) loadDetail(id)
    }

    private fun loadDetail(id: Int) {
        viewModelScope.launch {
            _detail.value = _detail.value.copy(loading = true)
            val o7 = runCatching { session.call { outages(id, 7) } }.getOrNull()
            val o30 = runCatching { session.call { outages(id, 30) } }.getOrNull()
            val rec = runCatching { session.call { recent(id, 10) } }.getOrDefault(emptyList())
            val logs = runCatching { session.call { ipLogs() } }.getOrDefault(emptyList()).filter { it.subdomainId == id }
            val hist = runCatching { session.call { expiryHistory(id) } }.getOrDefault(emptyList())
            if (_selectedId.value == id) _detail.value = DomainDetail(o7, o30, rec, logs, hist, loading = false)
        }
    }

    /** Chạy một thao tác ghi lên máy chủ rồi tải lại danh sách (và chi tiết nếu đang mở). */
    private fun write(okMessage: String, block: suspend () -> Unit) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                block()
                _message.value = okMessage
                _domains.value = runCatching { session.call { listSubdomains() } }.getOrDefault(_domains.value)
                _selectedId.value?.let { loadDetail(it) }
            } catch (e: Exception) {
                _message.value = errorText(e)
            } finally { _busy.value = false }
        }
    }

    fun saveInfo(id: Int, body: SubdomainInfoUpdate) = write("Đã lưu thông tin tên miền") { session.call { updateInfo(id, body) } }
    fun extend(id: Int, months: Int) = write("Đã gia hạn thêm $months tháng") { session.call { setCustomerExpiry(id, months = months) } }
    fun setExpiryDate(id: Int, date: String) = write("Đã đặt hạn dùng của khách") { session.call { setCustomerExpiry(id, date = date) } }
    fun clearExpiry(id: Int) = write("Đã bỏ hạn riêng của khách") { session.call { setCustomerExpiry(id, clear = true) } }
    fun checkPorts(id: Int) = write("Đã kiểm tra cổng") { session.call { checkPortsNow(id) } }
    fun delete(id: Int) = write("Đã xoá tên miền") { session.call { deleteSubdomain(id) }; _selectedId.value = null }

    fun create(prefix: String, rootId: Int, name: String, phone: String) = write("Đã tạo tên miền $prefix") {
        session.call {
            createSubdomain(SubdomainCreate(subdomainPrefix = prefix, rootDomainId = rootId,
                customerName = name.takeIf { it.isNotBlank() }, customerPhone = phone.takeIf { it.isNotBlank() }))
        }
    }
}
