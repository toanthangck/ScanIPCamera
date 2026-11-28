package com.scanipcamera.app.data.model

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import java.net.URLEncoder

data class RtspStreamInfo(
    val title: String,
    val description: String,
    val rtspUrl: String
)

object RtspHelper {

    fun generateStreams(
        device: CameraDevice,
        username: String = "admin",
        password: String = "",
        channel: Int = 1
    ): List<RtspStreamInfo> {
        // URLEncoder mã hoá khoảng trắng thành "+", nhưng trong phần userinfo của URI "+" là ký tự thường → phải dùng %20
        val userEnc = URLEncoder.encode(username, "UTF-8").replace("+", "%20")
        val passEnc = URLEncoder.encode(password, "UTF-8").replace("+", "%20")
        val auth = if (password.isNotEmpty()) "$userEnc:$passEnc@" else if (username.isNotEmpty()) "$userEnc@" else ""
        val ip = device.ipv4Address
        val port = if (device.rtspPort > 0) device.rtspPort else 554
        val ch = if (channel > 0) channel else 1

        return when (device.brand) {
            DeviceBrand.HIKVISION, DeviceBrand.EZVIZ -> listOf(
                RtspStreamInfo(
                    title = "Hikvision / EZVIZ - Luồng chính (Kênh $ch)",
                    description = "Độ nét cao nhất (Full HD / 2K), phù hợp xem chi tiết",
                    rtspUrl = "rtsp://$auth$ip:$port/Streaming/Channels/${ch}01"
                ),
                RtspStreamInfo(
                    title = "Hikvision / EZVIZ - Luồng phụ (Kênh $ch)",
                    description = "Băng thông nhẹ, xem mượt trên di động",
                    rtspUrl = "rtsp://$auth$ip:$port/Streaming/Channels/${ch}02"
                )
            )

            DeviceBrand.DAHUA, DeviceBrand.IMOU, DeviceBrand.KBVISION -> listOf(
                RtspStreamInfo(
                    title = "Dahua / IMOU / KBVISION - Luồng chính (Kênh $ch)",
                    description = "Độ phân giải gốc (Channel $ch, Subtype 0)",
                    rtspUrl = "rtsp://$auth$ip:$port/cam/realmonitor?channel=$ch&subtype=0"
                ),
                RtspStreamInfo(
                    title = "Dahua / IMOU / KBVISION - Luồng phụ (Kênh $ch)",
                    description = "Băng thông nhẹ, tốc độ cao (Channel $ch, Subtype 1)",
                    rtspUrl = "rtsp://$auth$ip:$port/cam/realmonitor?channel=$ch&subtype=1"
                )
            )

            DeviceBrand.TIANDY -> listOf(
                RtspStreamInfo(
                    title = "Tiandy - Luồng chính (Kênh $ch)",
                    description = "Độ phân giải cao (Channel $ch, Video 1)",
                    rtspUrl = if (ch == 1) "rtsp://$auth$ip:$port/video1" else "rtsp://$auth$ip:$port/video$ch"
                ),
                RtspStreamInfo(
                    title = "Tiandy - Luồng phụ (Kênh $ch)",
                    description = "Băng thông nhẹ, mượt mà trên di động (Video 2)",
                    rtspUrl = if (ch == 1) "rtsp://$auth$ip:$port/video2" else "rtsp://$auth$ip:$port/video${ch * 2}"
                ),
                RtspStreamInfo(
                    title = "Tiandy - Luồng ONVIF Live",
                    description = "Chuẩn live stream ONVIF Tiandy",
                    rtspUrl = "rtsp://$auth$ip:$port/live/ch${ch - 1}"
                )
            )

            DeviceBrand.UNIVIEW -> listOf(
                RtspStreamInfo(
                    title = "Uniview (UNV) - Luồng chính (Kênh $ch)",
                    description = "Unicast channel $ch stream 0",
                    rtspUrl = "rtsp://$auth$ip:$port/unicast/c$ch/s0/live"
                ),
                RtspStreamInfo(
                    title = "Uniview (UNV) - Luồng phụ (Kênh $ch)",
                    description = "Unicast channel $ch stream 1",
                    rtspUrl = "rtsp://$auth$ip:$port/unicast/c$ch/s1/live"
                )
            )

            DeviceBrand.XIONGMAI -> listOf(
                RtspStreamInfo(
                    title = "Xiongmai / XMeye - Luồng chính (Kênh $ch)",
                    description = "Standard Xiongmai RTSP channel $ch",
                    rtspUrl = "rtsp://$auth$ip:$port/user=$userEnc&password=$passEnc&channel=$ch&stream=0.sdp"
                ),
                RtspStreamInfo(
                    title = "Xiongmai / XMeye - Luồng phụ (Kênh $ch)",
                    description = "Channel $ch sub-stream",
                    rtspUrl = "rtsp://$auth$ip:$port/user=$userEnc&password=$passEnc&channel=$ch&stream=1.sdp"
                )
            )

            else -> listOf(
                RtspStreamInfo(
                    title = "Chuẩn ONVIF 1 (Chính - Kênh $ch)",
                    description = "Đường dẫn ONVIF thông dụng",
                    rtspUrl = "rtsp://$auth$ip:$port/onvif$ch"
                ),
                RtspStreamInfo(
                    title = "Chuẩn ONVIF 2 (Phụ / Live)",
                    description = "Đường dẫn RTSP phụ phổ thông",
                    rtspUrl = "rtsp://$auth$ip:$port/live/ch${ch - 1}"
                )
            )
        }
    }

    fun openInExternalPlayer(context: Context, rtspUrl: String, title: String) {
        val uri = Uri.parse(rtspUrl)
        val vlcIntent = Intent(Intent.ACTION_VIEW).apply {
            setPackage("org.videolan.vlc")
            setDataAndTypeAndNormalize(uri, "video/*")
            putExtra("title", title)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        try {
            context.startActivity(vlcIntent)
        } catch (_: Exception) {
            val generalIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndTypeAndNormalize(uri, "video/*")
                putExtra("title", title)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(Intent.createChooser(generalIntent, "Mở luồng camera bằng..."))
            } catch (_: Exception) {
                Toast.makeText(context, "Chưa cài VLC hoặc ứng dụng phát video!", Toast.LENGTH_LONG).show()
            }
        }
    }
}
