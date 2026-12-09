package com.scanipcamera.app.data.auth

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TechnicianNameTest {
    @Test fun suggest_only_when_blank_or_default() {
        assertTrue(shouldSuggestTechName(""))
        assertTrue(shouldSuggestTechName("Kỹ thuật viên"))
        assertFalse(shouldSuggestTechName("Trung"))
    }
}
