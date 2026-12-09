package com.scanipcamera.app.data.scanner

import com.scanipcamera.app.data.model.DeviceBrand
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CctvClassifierTest {
    @Test fun server_with_ssh_web_8000_is_not_cctv() =
        assertFalse(isLikelyCctv(setOf(22, 80, 8000), DeviceBrand.HIKVISION, "Kiểm tra mở port camera, đầu ghi · DDNS Camera Trung Thực"))

    @Test fun hikvision_camera_is_cctv() = assertTrue(isLikelyCctv(setOf(80, 554, 8000), DeviceBrand.HIKVISION, "Camera Hikvision"))

    @Test fun dahua_37777_is_cctv() = assertTrue(isLikelyCctv(setOf(80, 37777), DeviceBrand.UNKNOWN, ""))

    @Test fun nvr_with_ssh_and_rtsp_is_cctv() = assertTrue(isLikelyCctv(setOf(22, 80, 554, 8000), DeviceBrand.HIKVISION, "DS-7608NI"))

    @Test fun explicit_server_title_is_not_cctv() = assertFalse(isLikelyCctv(setOf(80, 554), DeviceBrand.UNKNOWN, "Media Server"))

    @Test fun plain_web_unknown_brand_is_not_cctv() = assertFalse(isLikelyCctv(setOf(80), DeviceBrand.UNKNOWN, ""))
}
