package com.scanipcamera.app.ui.theme

import androidx.compose.ui.graphics.Color

// Now in Android Style - Modern Material 3 Color Palette
// Primary Brand Tones (Modern Tech Indigo / Cobalt)
val PrimaryLight = Color(0xFF1E40AF)         // Blue 800
val OnPrimaryLight = Color(0xFFFFFFFF)
val PrimaryContainerLight = Color(0xFFDBEAFE) // Blue 100
val OnPrimaryContainerLight = Color(0xFF1E3A8A)

val PrimaryDark = Color(0xFF93C5FD)          // Blue 300
val OnPrimaryDark = Color(0xFF1E3A8A)
val PrimaryContainerDark = Color(0xFF1E40AF)
val OnPrimaryContainerDark = Color(0xFFDBEAFE)

// Secondary Tones (Teal / Cyan for Connectivity & Live Stream)
val SecondaryLight = Color(0xFF0F766E)       // Teal 700
val OnSecondaryLight = Color(0xFFFFFFFF)
val SecondaryContainerLight = Color(0xFFCCFBF1) // Teal 100
val OnSecondaryContainerLight = Color(0xFF115E59)

val SecondaryDark = Color(0xFF5EEAD4)        // Teal 300
val OnSecondaryDark = Color(0xFF134E4A)
val SecondaryContainerDark = Color(0xFF0F766E)
val OnSecondaryContainerDark = Color(0xFFCCFBF1)

// Tertiary Tones (Violet for NVR / Recorders / Storage)
val TertiaryLight = Color(0xFF6D28D9)        // Violet 700
val OnTertiaryLight = Color(0xFFFFFFFF)
val TertiaryContainerLight = Color(0xFFEDE9FE) // Violet 100
val OnTertiaryContainerLight = Color(0xFF5B21B6)

val TertiaryDark = Color(0xFFC4B5FD)         // Violet 300
val OnTertiaryDark = Color(0xFF4C1D95)
val TertiaryContainerDark = Color(0xFF6D28D9)
val OnTertiaryContainerDark = Color(0xFFEDE9FE)

// Neutral Background & Surface Tones (NiA Slate Scale)
val BackgroundLight = Color(0xFFF8FAFC)      // Slate 50
val OnBackgroundLight = Color(0xFF0F172A)    // Slate 900
val SurfaceLight = Color(0xFFFFFFFF)
val OnSurfaceLight = Color(0xFF0F172A)
val SurfaceVariantLight = Color(0xFFF1F5F9)  // Slate 100
val OnSurfaceVariantLight = Color(0xFF475569) // Slate 600
val OutlineLight = Color(0xFFCBD5E1)         // Slate 300
val OutlineVariantLight = Color(0xFFE2E8F0)  // Slate 200

val BackgroundDark = Color(0xFF0F172A)       // Slate 900
val OnBackgroundDark = Color(0xFFF8FAFC)
val SurfaceDark = Color(0xFF1E293B)          // Slate 800
val OnSurfaceDark = Color(0xFFF8FAFC)
val SurfaceVariantDark = Color(0xFF334155)   // Slate 700
val OnSurfaceVariantDark = Color(0xFF94A3B8) // Slate 400
val OutlineDark = Color(0xFF475569)          // Slate 600
val OutlineVariantDark = Color(0xFF334155)

// Status & Error Tones
val ErrorLight = Color(0xFFDC2626)
val OnErrorLight = Color(0xFFFFFFFF)
val ErrorContainerLight = Color(0xFFFEE2E2)
val OnErrorContainerLight = Color(0xFF991B1B)

val ErrorDark = Color(0xFFFCA5A5)
val OnErrorDark = Color(0xFF7F1D1D)
val ErrorContainerDark = Color(0xFF991B1B)
val OnErrorContainerDark = Color(0xFFFEE2E2)

// Online / Success Tone
val SuccessGreen = Color(0xFF10B981)
val SuccessContainerLight = Color(0xFFD1FAE5)
val WarningAmber = Color(0xFFF59E0B)
val WarningContainerLight = Color(0xFFFEF3C7)

// Brand Accents
val BrandDahua = Color(0xFFEA580C)
val BrandHikvision = Color(0xFFDC2626)
val BrandTiandy = Color(0xFF0D9488)
val BrandKbvision = Color(0xFF2563EB)
val BrandImou = Color(0xFFD97706)
val BrandUniview = Color(0xFF0284C7)
val BrandXiongmai = Color(0xFF059669)

// Brand Color Aliases for DeviceBrand compatibility
val HikvisionRed = BrandHikvision
val DahuaOrange = BrandDahua
val EzvizBlue = Color(0xFF007ACC)
val ImouYellow = BrandImou
val TiandyTeal = BrandTiandy
val UniviewBlue = BrandUniview
val KbvisionBlue = BrandKbvision
val XiongmaiGreen = BrandXiongmai
val OnvifGreen = Color(0xFF16A34A)
val UnknownGray = Color(0xFF64748B)

// Status Aliases for UI Components
val StatusActive = SuccessGreen
val StatusInactive = Color(0xFF94A3B8)
val StatusWarning = WarningAmber
val StatusError = Color(0xFFDC2626)
